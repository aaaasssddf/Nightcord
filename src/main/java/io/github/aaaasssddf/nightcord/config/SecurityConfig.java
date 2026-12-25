package io.github.aaaasssddf.nightcord.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.aaaasssddf.nightcord.adapter.FrontendAdapters;
import io.github.aaaasssddf.nightcord.adapter.LoginPlatforms;
import io.github.aaaasssddf.nightcord.filter.BearerAuthenticationFilter;
import io.github.aaaasssddf.nightcord.filter.ExternalLoginFlow;
import io.github.aaaasssddf.nightcord.security.LoginProviders;
import io.github.aaaasssddf.nightcord.security.OAuthClientAdapters;
import io.github.aaaasssddf.nightcord.service.AuthService;
import io.github.aaaasssddf.nightcord.service.SessionService;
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
    private static final String[] READ = {"/api/avatars/*", "/api/sites/*/views",
            LoginPlatforms.ICON_ROOT + "*.svg", LoginPlatforms.ICON_ROOT + "*.png",
            "/api/sites/*/pages/*/comments", "/api/sites/*/comments", "/api/attachments/*"};
    private static final String[] WRITE = {"/api/sites/*/views", "/api/sites/*/pages/*/comments", "/api/sites/*/comments",
            "/api/comments/*/attachments"};

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, SessionService sessions,
            AuthService authService, LoginProviders providers, ObjectMapper json,
            FrontendAdapters frontends, OAuthClientAdapters clients,
            @Value("${nightcord.auth.requests-per-minute}") int perMinute,
            @Value("${nightcord.allowed-origins}") List<String> origins) throws Exception {
        var cors = new CorsConfiguration();
        cors.setAllowedOrigins(origins);
        cors.setAllowedMethods(List.of("GET", "HEAD", "POST"));
        cors.setAllowedHeaders(List.of("Content-Type", "Authorization", "X-Upload-Token", "Range"));
        frontends.extraHeaders().forEach(cors::addAllowedHeader);
        cors.setExposedHeaders(List.of("Content-Range", "Accept-Ranges"));
        var source = new UrlBasedCorsConfigurationSource();
        // 跨域和授权读取同一组路由声明，避免新增协议时漏配其中一处。
        for (String path : READ) source.registerCorsConfiguration(path, cors);
        for (String path : WRITE) source.registerCorsConfiguration(path, cors);
        for (String path : frontends.paths()) source.registerCorsConfiguration(path, cors);
        var authCors = new CorsConfiguration(cors);
        authCors.setAllowedMethods(List.of("GET", "POST", "PUT"));
        source.registerCorsConfiguration("/api/auth/**", authCors);
        var accountRoutes = PathPatternRequestMatcher.withDefaults().matcher("/api/auth/**");
        var adminChallenge = new BasicAuthenticationEntryPoint();
        adminChallenge.setRealmName("Nightcord");
        if (!providers.options().isEmpty()) {
            var flow = new ExternalLoginFlow(authService, providers, perMinute, json, frontends);
            var resolver = new DefaultOAuth2AuthorizationRequestResolver(providers.clients(), LoginProviders.START);
            // 默认使用 PKCE。只有确实需要特殊处理的渠道才在自己的适配器中覆盖。
            var pkce = OAuth2AuthorizationRequestCustomizers.withPkce();
            resolver.setAuthorizationRequestCustomizer(builder -> builder.attributes(attributes -> {
                if (clients.usePkce((String) attributes.get(OAuth2ParameterNames.REGISTRATION_ID))) {
                    pkce.accept(builder);
                }
            }));
            http.addFilterBefore(flow, OAuth2AuthorizationRequestRedirectFilter.class)
                    .oauth2Login(login -> login.loginPage("/api/auth/providers")
                            .authorizedClientRepository(new HttpSessionOAuth2AuthorizedClientRepository())
                            .authorizationEndpoint(endpoint -> endpoint.authorizationRequestResolver(resolver)
                                    .authorizationRequestRepository(flow))
                            .tokenEndpoint(endpoint -> endpoint.accessTokenResponseClient(clients::exchange))
                            .userInfoEndpoint(endpoint -> endpoint.userService(clients::loadUser))
                            .successHandler(flow::success)
                            .failureHandler(flow::failure));
        }
        return http
                .cors(configurer -> configurer.configurationSource(source))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new BearerAuthenticationFilter(sessions, frontends), BasicAuthenticationFilter.class)
                .exceptionHandling(errors -> errors.authenticationEntryPoint((request, response, error) -> {
                    if (accountRoutes.matches(request) || frontends.bearerChallenge(request)) BearerAuthenticationFilter.unauthorized(response);
                    else adminChallenge.commence(request, response, error);
                }))
                .authorizeHttpRequests(auth -> auth
                        // 容器将请求转发到 /error 时，保留原始 HTTP 状态码。
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/providers").permitAll()
                        .requestMatchers("/api/auth/me", "/api/auth/logout", "/api/auth/logout-all").hasAuthority("ACCOUNT")
                        .requestMatchers("/api/auth/**", "/oauth2/**", "/login/oauth2/**").denyAll()
                        .requestMatchers("/admin/**", "/api/admin/**").hasRole("ADMIN")
                        .requestMatchers(frontends::requiresAccount).hasAuthority("ACCOUNT")
                        .requestMatchers(HttpMethod.GET, READ).permitAll()
                        .requestMatchers(HttpMethod.POST, WRITE).permitAll()
                        .requestMatchers(HttpMethod.HEAD, READ).permitAll()
                        .requestMatchers(frontends::permitsGuest).permitAll()
                        .anyRequest().authenticated())
                .httpBasic(basic -> basic.authenticationEntryPoint(adminChallenge))
                .csrf(csrf -> {
                    csrf.ignoringRequestMatchers("/api/**");
                    String[] exemptions = frontends.csrfExemptions();
                    if (exemptions.length > 0) csrf.ignoringRequestMatchers(exemptions);
                })
                .build();
    }
}
