package io.github.aaaasssddf.nightcord.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.aaaasssddf.nightcord.filter.BearerAuthenticationFilter;
import io.github.aaaasssddf.nightcord.filter.ExternalLoginFlow;
import io.github.aaaasssddf.nightcord.security.LoginProviders;
import io.github.aaaasssddf.nightcord.security.QqOAuthClient;
import io.github.aaaasssddf.nightcord.service.AuthService;
import io.github.aaaasssddf.nightcord.service.SessionService;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationEntryPoint;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
public class SecurityConfig {
    private static final String[] READ = {"/api/v2/conf", "/api/v2/conf/auth/providers", "/api/v2/user/status",
            "/artalk/nightcord-session.js", "/artalk/artalk-plugin-auth-0.0.4.js", "/artalk/icons/*.svg",
            "/artalk/icons/qq-login.png", "/api/avatars/*", "/waline/session.js",
            "/ui/login", "/waline/*/ui/login",
            "/api/v2/comments", "/api/v2/stats/page_comment", "/api/v2/stats/page_pv",
            "/api/article", "/waline/*/api/article", "/api/sites/*/views",
            "/api/v2/comments/*", "/api/v2/user", "/api/v2/notifies", "/api/comment", "/waline/*/api/comment",
            "/api/sites/*/pages/*/comments", "/api/sites/*/comments", "/api/attachments/*"};
    private static final String[] WRITE = {"/api/v2/comments", "/api/comment", "/waline/*/api/comment",
            "/api/v2/pages/pv", "/api/article", "/waline/*/api/article", "/api/sites/*/views",
            "/api/twikoo", "/api/twikoo/*", "/api/sites/*/pages/*/comments", "/api/sites/*/comments",
            "/api/comments/*/attachments"};

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, SessionService sessions,
            AuthService authService, LoginProviders providers, ObjectMapper json,
            @Value("${nightcord.auth.requests-per-minute}") int perMinute,
            @Value("${nightcord.allowed-origins}") List<String> origins) throws Exception {
        var cors = new CorsConfiguration();
        cors.setAllowedOrigins(origins);
        cors.setAllowedMethods(List.of("GET", "HEAD", "POST"));
        cors.setAllowedHeaders(List.of("Content-Type", "Authorization", "X-Artalk-Guest", "X-Upload-Token", "Range"));
        cors.setExposedHeaders(List.of("Content-Range", "Accept-Ranges"));
        var source = new UrlBasedCorsConfigurationSource();
        for (String path : READ) source.registerCorsConfiguration(path, cors);
        for (String path : WRITE) source.registerCorsConfiguration(path, cors);
        var authCors = new CorsConfiguration(cors);
        authCors.setAllowedMethods(List.of("GET", "POST", "PUT"));
        source.registerCorsConfiguration("/api/auth/**", authCors);
        var accountRoutes = PathPatternRequestMatcher.withDefaults().matcher("/api/auth/**");
        var artalkRoutes = PathPatternRequestMatcher.withDefaults().matcher("/api/v2/**");
        source.registerCorsConfiguration("/api/v2/auth/merge", cors);
        source.registerCorsConfiguration("/api/v2/auth/logout", cors);
        var adminChallenge = new BasicAuthenticationEntryPoint();
        adminChallenge.setRealmName("Nightcord");
        if (!providers.options().isEmpty()) {
            var flow = new ExternalLoginFlow(authService, providers, perMinute, json);
            var resolver = new DefaultOAuth2AuthorizationRequestResolver(providers.clients(), LoginProviders.START);
            // QQ 互联未公布 PKCE 参数，其他渠道继续启用 PKCE。所有渠道都由 Spring 校验 state。
            var pkce = OAuth2AuthorizationRequestCustomizers.withPkce();
            resolver.setAuthorizationRequestCustomizer(builder -> builder.attributes(attributes -> {
                if (!QqOAuthClient.REGISTRATION_ID.equals(attributes.get(OAuth2ParameterNames.REGISTRATION_ID))) {
                    pkce.accept(builder);
                }
            }));
            http.addFilterBefore(flow, OAuth2AuthorizationRequestRedirectFilter.class)
                    .oauth2Login(login -> login.loginPage("/api/auth/providers")
                            .authorizedClientRepository(new HttpSessionOAuth2AuthorizedClientRepository())
                            .authorizationEndpoint(endpoint -> endpoint.authorizationRequestResolver(resolver)
                                    .authorizationRequestRepository(flow))
                            .successHandler(flow::success)
                            .failureHandler(flow::failure));
            if (providers.clients().findByRegistrationId(QqOAuthClient.REGISTRATION_ID) != null) {
                var qq = new QqOAuthClient();
                var standardTokens = new RestClientAuthorizationCodeTokenResponseClient();
                var standardUsers = new DefaultOAuth2UserService();
                http.oauth2Login(login -> login
                        .tokenEndpoint(endpoint -> endpoint.accessTokenResponseClient(grant ->
                                QqOAuthClient.REGISTRATION_ID.equals(grant.getClientRegistration().getRegistrationId())
                                        ? qq.exchange(grant) : standardTokens.getTokenResponse(grant)))
                        .userInfoEndpoint(endpoint -> endpoint.userService(request ->
                                QqOAuthClient.REGISTRATION_ID.equals(request.getClientRegistration().getRegistrationId())
                                        ? qq.loadUser(request) : standardUsers.loadUser(request))));
            }
        }
        return http
                .cors(configurer -> configurer.configurationSource(source))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new BearerAuthenticationFilter(sessions), BasicAuthenticationFilter.class)
                .exceptionHandling(errors -> errors.authenticationEntryPoint((request, response, error) -> {
                    if (accountRoutes.matches(request) || artalkRoutes.matches(request)) BearerAuthenticationFilter.unauthorized(response);
                    else adminChallenge.commence(request, response, error);
                }))
                .authorizeHttpRequests(auth -> auth
                        // 容器将请求转发到 /error 时，保留原始 HTTP 状态码。
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/providers").permitAll()
                        .requestMatchers("/api/auth/me", "/api/auth/logout", "/api/auth/logout-all").hasAuthority("ACCOUNT")
                        .requestMatchers(HttpMethod.GET, "/api/v2/auth/merge").hasAuthority("ACCOUNT")
                        .requestMatchers(HttpMethod.POST, "/api/v2/user", "/api/v2/auth/logout").hasAuthority("ACCOUNT")
                        .requestMatchers("/api/auth/**", "/oauth2/**", "/login/oauth2/**").denyAll()
                        .requestMatchers(HttpMethod.GET, READ).permitAll()
                        .requestMatchers(HttpMethod.POST, WRITE).permitAll()
                        .requestMatchers(HttpMethod.HEAD, READ).permitAll()
                        .requestMatchers("/admin/**", "/api/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .httpBasic(basic -> basic.authenticationEntryPoint(adminChallenge))
                .csrf(csrf -> csrf.ignoringRequestMatchers("/api/**", "/waline/*/api/comment", "/waline/*/api/article"))
                .build();
    }
}
