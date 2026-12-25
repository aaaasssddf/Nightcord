package io.github.aaaasssddf.nightcord.filter;

import io.github.aaaasssddf.nightcord.adapter.FrontendAdapters;
import io.github.aaaasssddf.nightcord.service.SessionService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.regex.Pattern;

public class BearerAuthenticationFilter extends OncePerRequestFilter {
    private static final Pattern BEARER = Pattern.compile("(?i:Bearer) +([A-Za-z0-9_-]{43})");
    private final SessionService sessions;
    private final FrontendAdapters frontends;

    public BearerAuthenticationFilter(SessionService sessions, FrontendAdapters frontends) {
        this.sessions = sessions;
        this.frontends = frontends;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return frontends.ignoresBearer(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var headers = request.getHeaders(HttpHeaders.AUTHORIZATION);
        String header = headers.hasMoreElements() ? headers.nextElement() : null;
        if (headers.hasMoreElements()) {
            unauthorized(response);
            return;
        }
        if (header != null && header.regionMatches(true, 0, "Bearer", 0, 6)) {
            var match = BEARER.matcher(header);
            var account = match.matches() ? sessions.authenticate(match.group(1)).orElse(null) : null;
            if (account == null) {
                // 登录会话失效后应拒绝请求，避免意外以游客身份发评。
                unauthorized(response, frontends.forRequest(request).expiredSession("GET".equals(request.getMethod())));
                return;
            }
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(account, null,
                    AuthorityUtils.createAuthorityList("ACCOUNT", "ROLE_" + account.role())));
            SecurityContextHolder.setContext(context);
        }
        chain.doFilter(request, response);
    }

    public static void unauthorized(HttpServletResponse response) throws IOException {
        unauthorized(response, FrontendAdapters.NATIVE.expiredSession(false));
    }

    private static void unauthorized(HttpServletResponse response, String body) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(body);
    }
}
