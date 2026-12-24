package com.nightcord.config;

import com.nightcord.filter.BearerAuthenticationFilter;
import com.nightcord.filter.ExternalLoginFlow;
import com.nightcord.security.LoginProviders;
import com.nightcord.service.AuthService;
import com.nightcord.service.SessionService;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationEntryPoint;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
public class SecurityConfig {
    private static final String[] READ = {"/api/v2/conf", "/api/v2/comments", "/api/v2/stats/page_comment",
            "/api/v2/comments/*", "/api/v2/user", "/api/v2/notifies", "/api/comment", "/waline/*/api/comment",
            "/api/sites/*/pages/*/comments", "/api/sites/*/comments", "/api/attachments/*"};
    private static final String[] WRITE = {"/api/v2/comments", "/api/comment", "/waline/*/api/comment",
            "/api/twikoo", "/api/twikoo/*", "/api/sites/*/pages/*/comments", "/api/sites/*/comments",
            "/api/comments/*/attachments"};

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, SessionService sessions,
            AuthService authService, LoginProviders providers,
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
        var adminChallenge = new BasicAuthenticationEntryPoint();
        adminChallenge.setRealmName("Nightcord");
        if (!providers.options().isEmpty()) {
            var flow = new ExternalLoginFlow(authService, providers, origins, perMinute);
            var resolver = new DefaultOAuth2AuthorizationRequestResolver(providers.clients(), LoginProviders.START);
            resolver.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());
            http.addFilterBefore(flow, OAuth2AuthorizationRequestRedirectFilter.class)
                    .oauth2Login(login -> login.loginPage("/api/auth/providers")
                            .authorizedClientRepository(new HttpSessionOAuth2AuthorizedClientRepository())
                            .authorizationEndpoint(endpoint -> endpoint.authorizationRequestResolver(resolver)
                                    .authorizationRequestRepository(flow))
                            .successHandler(flow::success)
                            .failureHandler(flow::failure));
        }
        return http
                .cors(configurer -> configurer.configurationSource(source))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new BearerAuthenticationFilter(sessions), BasicAuthenticationFilter.class)
                .exceptionHandling(errors -> errors.authenticationEntryPoint((request, response, error) -> {
                    if (accountRoutes.matches(request)) BearerAuthenticationFilter.unauthorized(response);
                    else adminChallenge.commence(request, response, error);
                }))
                .authorizeHttpRequests(auth -> auth
                        // 容器将请求转发到 /error 时，保留原始 HTTP 状态码。
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/providers").permitAll()
                        .requestMatchers("/api/auth/me", "/api/auth/logout", "/api/auth/logout-all").hasAuthority("ACCOUNT")
                        .requestMatchers("/api/auth/**", "/oauth2/**", "/login/oauth2/**").denyAll()
                        .requestMatchers(HttpMethod.GET, READ).permitAll()
                        .requestMatchers(HttpMethod.POST, WRITE).permitAll()
                        .requestMatchers(HttpMethod.HEAD, READ).permitAll()
                        .requestMatchers("/admin/**", "/api/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .httpBasic(basic -> basic.authenticationEntryPoint(adminChallenge))
                .csrf(csrf -> csrf.ignoringRequestMatchers("/api/**", "/waline/*/api/comment"))
                .build();
    }
}

