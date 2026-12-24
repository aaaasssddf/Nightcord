package com.nightcord.filter;

import com.nightcord.security.LoginProviders;
import com.nightcord.service.AuthService;
import com.nightcord.service.SessionService;
import com.nightcord.util.OpaqueTokens;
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
import java.net.URI;
import java.util.List;

/** 仅在第三方授权跳转期间使用 HttpSession，API 请求使用 Nightcord 签发的 Bearer 令牌。 */
public final class ExternalLoginFlow extends OncePerRequestFilter
        implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {
    private static final String ORIGIN = ExternalLoginFlow.class.getName() + ".origin";
    private static final RequestMatcher START = PathPatternRequestMatcher.withDefaults()
            .matcher(LoginProviders.START + "/{id}");
    private final HttpSessionOAuth2AuthorizationRequestRepository pending =
            new HttpSessionOAuth2AuthorizationRequestRepository();
    private final AuthService auth;
    private final LoginProviders providers;
    private final List<String> origins;
    private final AuthRateLimit limit;

    public ExternalLoginFlow(AuthService auth, LoginProviders providers, List<String> origins, int perMinute) {
        this.auth = auth;
        this.providers = providers;
        this.origins = origins;
        this.limit = new AuthRateLimit(perMinute);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        var start = START.matcher(request);
        if (start.isMatch()) {
            String origin = request.getParameter("origin");
            if (!"GET".equals(request.getMethod()) || !allowed(origin)) {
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
        }
        chain.doFilter(request, response);
    }

    private boolean allowed(String origin) {
        if (origin == null || !origins.contains(origin)) return false;
        try {
            URI uri = URI.create(origin);
            return ("https".equals(uri.getScheme()) || "http".equals(uri.getScheme())) && uri.getHost() != null
                    && uri.getRawUserInfo() == null && uri.getRawPath().isEmpty()
                    && uri.getRawQuery() == null && uri.getRawFragment() == null;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    @Override
    public void saveAuthorizationRequest(OAuth2AuthorizationRequest authorization,
                                         HttpServletRequest request, HttpServletResponse response) {
        // 将通过白名单校验的发起页来源与 Spring 的 state 绑定，回调时不再从请求参数读取来源。
        if (authorization != null) {
            authorization = OAuth2AuthorizationRequest.from(authorization)
                    .attributes(attrs -> attrs.put(ORIGIN, request.getAttribute(ORIGIN))).build();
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
        return saved;
    }

    public void success(HttpServletRequest request, HttpServletResponse response, Authentication result)
            throws IOException {
        String origin = (String) request.getAttribute(ORIGIN);
        clearTemporarySession(request);
        if (!allowed(origin) || !(result instanceof OAuth2AuthenticationToken token) || !matchesProtocol(token)) {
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
        // 页面只插入 Base64URL 编码的值和已校验的 HTTP(S) 来源，不包含第三方平台的令牌。
        String nonce = OpaqueTokens.generate();
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'; script-src 'nonce-" + nonce + "'");
        response.setContentType("text/html;charset=UTF-8");
        response.getWriter().write("""
                <!doctype html><meta charset="utf-8"><title>Nightcord</title>
                <p>登录已完成，请返回评论页。</p>
                <script nonce="%s">
                if (window.opener) {
                    window.opener.postMessage({type:'nightcord:login',token:'%s'},'%s');
                    window.close();
                }
                </script>
                """.formatted(nonce, login.token(), origin));
    }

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
