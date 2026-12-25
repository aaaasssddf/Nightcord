package io.github.aaaasssddf.nightcord.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.aaaasssddf.nightcord.security.LoginProviders;
import io.github.aaaasssddf.nightcord.service.AuthService;
import io.github.aaaasssddf.nightcord.service.SessionService;
import io.github.aaaasssddf.nightcord.util.OpaqueTokens;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizationRequestRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.Map;

/** 仅在第三方授权跳转期间使用 HttpSession，API 请求使用 Nightcord 签发的 Bearer 令牌。 */
public final class ExternalLoginFlow extends OncePerRequestFilter
        implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {
    private static final String ORIGIN = ExternalLoginFlow.class.getName() + ".origin";
    private static final String CLIENT = ExternalLoginFlow.class.getName() + ".client";
    private static final RequestMatcher START = PathPatternRequestMatcher.withDefaults()
            .matcher(LoginProviders.START + "/{id}");
    private final HttpSessionOAuth2AuthorizationRequestRepository pending =
            new HttpSessionOAuth2AuthorizationRequestRepository();
    private final AuthService auth;
    private final LoginProviders providers;
    private final AuthRateLimit limit;
    private final ObjectMapper json;

    public ExternalLoginFlow(AuthService auth, LoginProviders providers, int perMinute, ObjectMapper json) {
        this.auth = auth;
        this.providers = providers;
        this.limit = new AuthRateLimit(perMinute);
        this.json = json;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        var start = START.matcher(request);
        if (start.isMatch()) {
            String origin = request.getParameter("origin");
            if (!"GET".equals(request.getMethod()) || !providers.allowsOrigin(origin)) {
                response.sendError(403);
                return;
            }
            if (providers.options().stream().noneMatch(p -> p.id().equals(start.getVariables().get("id")))) {
                response.sendError(404);
                return;
            }
            try {
                limit.check(request.getRemoteAddr());
            } catch (ResponseStatusException exception) {
                response.sendError(exception.getStatusCode().value());
                return;
            }
            request.setAttribute(ORIGIN, origin);
            String client = request.getParameter("client");
            request.setAttribute(CLIENT, "artalk".equals(client) || "waline".equals(client) ? client : "native");
        }
        chain.doFilter(request, response);
    }

    @Override
    public void saveAuthorizationRequest(OAuth2AuthorizationRequest authorization,
                                         HttpServletRequest request, HttpServletResponse response) {
        // 来源和回调协议都绑定到本次授权，不接受回调 URL 对它们的覆盖。
        if (authorization != null) {
            authorization = OAuth2AuthorizationRequest.from(authorization)
                    .attributes(attrs -> {
                        attrs.put(ORIGIN, request.getAttribute(ORIGIN));
                        attrs.put(CLIENT, request.getAttribute(CLIENT));
                    }).build();
        }
        pending.saveAuthorizationRequest(authorization, request, response);
    }

    @Override
    public OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
        return pending.loadAuthorizationRequest(request);
    }

    @Override
    public OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest request,
                                                                  HttpServletResponse response) {
        var saved = pending.removeAuthorizationRequest(request, response);
        if (saved == null) return null;
        String id = saved.getAttribute(OAuth2ParameterNames.REGISTRATION_ID);
        if (!request.getRequestURI().equals(request.getContextPath() + "/login/oauth2/code/" + id)) return null;
        request.setAttribute(ORIGIN, saved.getAttribute(ORIGIN));
        request.setAttribute(CLIENT, saved.getAttribute(CLIENT));
        return saved;
    }

    public void success(HttpServletRequest request, HttpServletResponse response, Authentication result)
            throws IOException {
        String origin = (String) request.getAttribute(ORIGIN);
        clearTemporarySession(request);
        if (!providers.allowsOrigin(origin) || !(result instanceof OAuth2AuthenticationToken token) || !matchesProtocol(token)) {
            response.sendError(401);
            return;
        }
        SessionService.Login login;
        try {
            login = auth.login(token);
        } catch (ResponseStatusException denied) {
            response.sendError(denied.getStatusCode().value());
            return;
        }
        // 第三方平台令牌留在服务端，只把本站会话交给授权发起时已验证的来源。
        String nonce = OpaqueTokens.generate();
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'; script-src 'nonce-" + nonce + "'");
        response.setContentType("text/html;charset=UTF-8");
        String script = switch ((String) request.getAttribute(CLIENT)) {
            case "waline" -> walineCallback(login, origin);
            case "artalk" -> ARTALK_CALLBACK.formatted(login.token(), origin);
            default -> NATIVE_CALLBACK.formatted(login.token(), origin);
        };
        response.getWriter().write("""
                <!doctype html><meta charset="utf-8"><title>Nightcord</title>
                <p>登录已完成，请返回评论页。</p>
                <script nonce="%s">%s</script>
                """.formatted(nonce, script));
    }

    private String walineCallback(SessionService.Login login, String origin) throws IOException {
        var user = login.user();
        // Waline 的普通读者类型为 guest。评论作者和邮箱以服务端会话为准。
        var data = Map.of("token", login.token(), "objectId", user.id(), "display_name", user.nickname(),
                "email", "", "url", user.website() == null ? "" : user.website(), "type", "guest",
                "avatar", user.avatarUrl() == null ? "/artalk/icons/guest.svg" : user.avatarUrl());
        // 昵称等用户资料不可直接插入内联脚本，尤其要防止结束 script 标签。
        String payload = json.writeValueAsString(data).replace("<", "\\u003c");
        return """
                if (window.opener) {
                    const data = %s;
                    data.avatar = new URL('../../..' + data.avatar, location.href).href;
                    window.opener.postMessage({type:'userInfo', data}, '%s');
                }
                """.formatted(payload, origin);
    }

    private static final String NATIVE_CALLBACK = """
            if (window.opener) {
                window.opener.postMessage({type:'nightcord:login',token:'%s'},'%s');
                window.close();
            }
            """;

    // 官方插件会轮询弹窗，收到成功消息后由插件关闭窗口。
    private static final String ARTALK_CALLBACK = """
            const origin = '%2$s';
            function reply(event) {
                if (!window.opener || event.source !== window.opener || event.origin !== origin
                    || event.data?.type !== 'ATK_LOGIN') return;
                window.removeEventListener('message', reply);
                window.opener.postMessage({type:'ATK_AUTH_CALLBACK',payload:'%1$s'}, origin);
            }
            window.addEventListener('message', reply);
            """;

    private boolean matchesProtocol(OAuth2AuthenticationToken token) {
        String protocol = token.getPrincipal() instanceof OidcUser ? "OIDC" : "OAuth2";
        return providers.options().stream().anyMatch(p -> p.id().equals(token.getAuthorizedClientRegistrationId())
                && p.protocol().equals(protocol));
    }

    public void failure(HttpServletRequest request, HttpServletResponse response, AuthenticationException failure)
            throws IOException {
        if (request.getAttribute(ORIGIN) != null) clearTemporarySession(request);
        response.sendError(401);
    }

    private void clearTemporarySession(HttpServletRequest request) {
        SecurityContextHolder.clearContext();
        var session = request.getSession(false);
        if (session != null) session.invalidate();
    }
}
