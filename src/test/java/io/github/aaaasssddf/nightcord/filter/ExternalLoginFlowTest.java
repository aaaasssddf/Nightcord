package io.github.aaaasssddf.nightcord.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class ExternalLoginFlowTest {
    private static final String ORIGIN = "https://blog.example";
    private static final String ISSUER = "https://id.example.test";
    private static final String START = "/oauth2/authorization/{id}";
    private static final String CALLBACK = "/login/oauth2/code/{id}";
    private static final String ARTALK_PROVIDERS = "/api/v2/conf/auth/providers";
    private static HttpServer provider;
    private static volatile String nonce;
    private static volatile String exchangeBody;
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired MockMvc mvc;

    // 令牌、UserInfo 和 JWKS 接口均由本机回环地址提供，Spring 仍会实际执行授权码交换。
    @TestConfiguration
    static class Clients {
        @Bean
        ClientRegistrationRepository testClients() throws Exception {
            var key = new RSAKeyGenerator(2048).keyID("test-key").generate();
            provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            String base = "http://127.0.0.1:" + provider.getAddress().getPort();
            provider.createContext("/me", e -> respond(e, Map.of("id", "101", "login", "Reader101")));
            provider.createContext("/keys", e -> respond(e, new JWKSet(key.toPublicJWK()).toJSONObject()));
            provider.createContext("/token", e -> {
                exchangeBody = new String(e.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                if (exchangeBody.contains("code=oidc-code")) {
                    try {
                        var now = Instant.now();
                        var claims = new JWTClaimsSet.Builder().issuer(ISSUER).subject("101").audience("client")
                                .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(180)))
                                .claim("nonce", nonce).claim("preferred_username", "Oidc101").build();
                        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
                        jwt.sign(new RSASSASigner(key));
                        respond(e, Map.of("token_type", "Bearer", "access_token", "upstream-only",
                                "id_token", jwt.serialize(), "scope", "openid"));
                    } catch (Exception failure) {
                        throw new IOException(failure);
                    }
                } else {
                    respond(e, Map.of("token_type", "Bearer", "access_token", "upstream-only"));
                }
            });
            provider.start();
            return new InMemoryClientRegistrationRepository(
                    registration("git", base).scope("read").userInfoUri(base + "/me").userNameAttributeName("id").build(),
                    registration("idp", base).scope("openid").issuerUri(ISSUER).jwkSetUri(base + "/keys").build());
        }

        private ClientRegistration.Builder registration(String id, String base) {
            return ClientRegistration.withRegistrationId(id).clientId("client").clientSecret("local-client-secret")
                    .clientName(id).authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .authorizationUri(base + "/authorize").tokenUri(base + "/token")
                    .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}");
        }

        private void respond(HttpExchange exchange, Object payload) throws IOException {
            byte[] bytes = JSON.writeValueAsBytes(payload);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        }
    }

    @AfterAll
    static void stop() {
        if (provider != null) provider.stop(0);
    }

    private record Pending(MockHttpSession session, String state) {}

    private Pending start(String id) throws Exception {
        return start(id, get(START, id).param("origin", ORIGIN));
    }

    private Pending start(String id, MockHttpServletRequestBuilder request) throws Exception {
        var result = mvc.perform(request).andExpect(status().isFound()).andReturn();
        var location = UriComponentsBuilder.fromUriString(result.getResponse().getRedirectedUrl()).build();
        assertThat(location.getPath()).isEqualTo("/authorize");
        var redirect = location.getQueryParams();
        assertThat(redirect.getFirst("code_challenge_method")).isEqualTo("S256");
        nonce = redirect.getFirst("nonce");
        if ("idp".equals(id)) assertThat(nonce).isNotBlank();
        return new Pending((MockHttpSession) result.getRequest().getSession(false),
                URLDecoder.decode(redirect.getFirst("state"), StandardCharsets.UTF_8));
    }

    private String callback(Pending pending, String id, String code, String forgedClient) throws Exception {
        var result = mvc.perform(get(CALLBACK, id).session(pending.session())
                        .param("state", pending.state()).param("code", code)
                        .param("origin", "https://untrusted.example").param("client", forgedClient))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().string("Content-Security-Policy", containsString("script-src 'nonce-")))
                .andReturn().getResponse().getContentAsString();
        assertThat(result).contains("window.opener", ORIGIN)
                .doesNotContain("untrusted.example", "upstream-only", "local-client-secret");
        assertThat(exchangeBody).contains("code_verifier=");
        assertThat(pending.session().isInvalid()).isTrue();
        return result;
    }

    private long signIn(String id, String code, String nickname) throws Exception {
        var result = callback(start(id), id, code, "artalk");
        assertThat(result).contains("nightcord:login").doesNotContain("ATK_AUTH_CALLBACK");
        var matcher = Pattern.compile("token:'([A-Za-z0-9_-]{43})'").matcher(result);
        assertThat(matcher.find()).isTrue();
        var response = mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + matcher.group(1)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nickname").value(nickname))
                .andExpect(jsonPath("$.role").value("USER")).andReturn().getResponse();
        return JSON.readTree(response.getContentAsByteArray()).get("id").asLong();
    }

    @Test
    void bothFlowsIssueBearerSessionsAndKeepTheAdminSeparate() throws Exception {
        mvc.perform(get("/api/auth/providers")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].protocol").value("OAuth2"))
                .andExpect(jsonPath("$[1].protocol").value("OIDC"))
                .andExpect(content().string(not(containsString("local-client-secret"))));
        long oauth = signIn("git", "oauth-code", "Reader101");
        long oidc = signIn("idp", "oidc-code", "Oidc101");
        assertThat(oauth).isNotEqualTo(oidc);
        assertThat(signIn("git", "new-code", "Reader101")).isEqualTo(oauth);
        mvc.perform(get("/api/admin/users").with(httpBasic("test-admin", "test-only-not-for-deployment")))
                .andExpect(status().isOk());
    }

    @Test
    void walinePickerAndCallbackUseOnlyTheApprovedBlogAndActiveProviders() throws Exception {
        var html = mvc.perform(get("/waline/Hexo/ui/login").header("Referer", ORIGIN + "/post/"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", containsString("no-store")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("选择登录方式", "data-provider=\"git\"", "data-provider=\"idp\"", "返回评论")
                .doesNotContain("local-client-secret", "password", "github");
        var href = Pattern.compile("href=\"(/oauth2/authorization/git[^\"]*)\"").matcher(html);
        assertThat(href.find()).isTrue();
        var pending = start("git", get(URI.create(href.group(1).replace("&amp;", "&"))));
        String result = callback(pending, "git", "waline-code", "artalk");
        assertThat(result).contains("type:'userInfo'", "\"display_name\":\"Reader101\"", "\"objectId\"")
                .doesNotContain("ATK_AUTH_CALLBACK", "nightcord:login", "?token=");
        var token = Pattern.compile("\"token\":\"([A-Za-z0-9_-]{43})\"").matcher(result);
        assertThat(token.find()).isTrue();
        String bearer = "Bearer " + token.group(1);
        mvc.perform(post("/waline/Hexo/api/comment").header("Authorization", bearer)
                        .contentType("application/json").content("""
                                {"url":"/waline","nick":"Another","comment":"Hello"}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.nick").value("Reader101"));
        mvc.perform(post("/api/auth/logout").header("Authorization", bearer)).andExpect(status().isNoContent());
        mvc.perform(get("/waline/Hexo/api/comment").param("path", "/waline").header("Authorization", bearer))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.errno").value(401));
    }

    @Test
    void walineLoginPagesAcceptOnlyTrustedDestinations() throws Exception {
        mvc.perform(get("/ui/login").param("origin", ORIGIN))
                .andExpect(status().isOk()).andExpect(content().string(containsString("client=waline")));
        mvc.perform(get("/waline/session.js").header("Origin", ORIGIN))
                .andExpect(status().isOk()).andExpect(content().string(containsString("WALINE_USER")));
        mvc.perform(get("/waline/Hexo/ui/login").param("origin", ORIGIN + ".evil.test"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/ui/login").header("Referer", ORIGIN + "@evil.test/"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/ui/login").header("Referer", "bad referrer"))
                .andExpect(status().isForbidden());
    }

    @Test
    void artalkDiscoversBothProvidersAndUsesTheirSessionsForComments() throws Exception {
        mvc.perform(get("/api/v2/conf").header("Origin", ORIGIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.frontend_conf.pluginURLs").value(hasItem(containsString("artalk-plugin-auth"))));
        var response = mvc.perform(get(ARTALK_PROVIDERS).header("Origin", ORIGIN))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", ORIGIN))
                .andExpect(jsonPath("$.anonymous").value(true))
                .andExpect(content().string(not(containsString("local-client-secret"))))
                .andReturn().getResponse();
        var providers = JSON.readTree(response.getContentAsByteArray()).path("providers");
        assertThat(providers.findValuesAsText("name")).containsExactlyInAnyOrder("git", "idp", "skip");
        for (var option : providers) {
            String id = option.path("name").asText();
            if ("skip".equals(id)) continue;
            assertThat(option.path("label").asText()).isNotBlank();
            assertThat(option.path("icon").isTextual()).isTrue();
            String path = option.path("path").asText();
            assertThat(path).startsWith("/").doesNotStartWith("//");
            // 按插件收到的路径直接打开弹窗，保留服务端生成的查询参数和编码。
            var pending = start(id, get(URI.create(path)));
            boolean oidc = "idp".equals(id);
            String page = callback(pending, id, oidc ? "oidc-code" : "oauth-code", "native");
            assertThat(page).contains("ATK_LOGIN", "ATK_AUTH_CALLBACK").doesNotContain("nightcord:login");
            var payload = Pattern.compile("payload['\"]?\\s*:\\s*['\"]([A-Za-z0-9_-]{43})['\"]").matcher(page);
            assertThat(payload.find()).isTrue();
            checkArtalkSession("Bearer " + payload.group(1), oidc ? "Oidc101" : "Reader101", oidc ? "oidc" : "oauth2");
        }
    }

    private void checkArtalkSession(String bearer, String nickname, String badge) throws Exception {
        var user = mvc.perform(get("/api/v2/user").header("Origin", ORIGIN).header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.is_login").value(true))
                .andExpect(jsonPath("$.user.auth_provider").value(badge))
                .andExpect(content().string(not(containsString(ISSUER))))
                .andExpect(jsonPath("$.user.name").value(nickname)).andReturn().getResponse();
        long userId = JSON.readTree(user.getContentAsByteArray()).at("/user/id").asLong();
        assertThat(userId).isPositive();
        mvc.perform(get("/api/v2/auth/merge").header("Origin", ORIGIN).header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.need_merge").value(false))
                .andExpect(jsonPath("$.user_names").isEmpty());
        mvc.perform(get("/api/v2/user/status").header("Origin", ORIGIN).header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.is_login").value(true))
                .andExpect(jsonPath("$.auth_provider").value(badge))
                .andExpect(jsonPath("$.is_admin").value(false));
        mvc.perform(post("/api/v2/comments").header("Origin", ORIGIN).header("Authorization", bearer)
                        .contentType("application/json").content("""
                                {"page_key":"artalk-login","content":"Hello","name":"Forged","user_id":9999}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nick").value(nickname))
                .andExpect(jsonPath("$.auth_provider").value(badge))
                .andExpect(content().string(not(containsString(ISSUER))))
                .andExpect(jsonPath("$.user_id").value(userId));
        mvc.perform(post("/api/v2/auth/logout").header("Origin", ORIGIN).header("Authorization", bearer))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v2/user").header("Authorization", bearer)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").header("Authorization", bearer)).andExpect(status().isUnauthorized());
    }

    @Test
    void loadsArtalkScriptsForAllowedSameOriginWithoutAnOriginHeader() throws Exception {
        // MockMvc 在 URL 省略端口时会给模拟请求保留默认值 80。
        String server = ORIGIN + ":443";
        var response = mvc.perform(get(server + "/api/v2/conf"))
                .andExpect(status().isOk()).andReturn().getResponse();
        var scripts = JSON.readTree(response.getContentAsByteArray()).at("/frontend_conf/pluginURLs");
        assertThat(scripts.size()).isEqualTo(2);
        for (var script : scripts) {
            mvc.perform(get(script.asText())).andExpect(status().isOk())
                    .andExpect(content().string(containsString("ArtalkPlugins")));
        }
        mvc.perform(get(server + ARTALK_PROVIDERS)).andExpect(status().isOk())
                .andExpect(jsonPath("$.providers[0].path").value(containsString("origin=https%3A%2F%2Fblog.example")));
        mvc.perform(get("https://unknown.example" + ARTALK_PROVIDERS)).andExpect(status().isOk())
                .andExpect(jsonPath("$.providers").isEmpty());
    }

    @Test
    void artalkCorsAllowsTheBlogAndRejectsUntrustedOrigins() throws Exception {
        mvc.perform(options("/api/v2/auth/logout").header("Origin", ORIGIN)
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Authorization,Content-Type"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", ORIGIN))
                .andExpect(header().string("Access-Control-Allow-Headers", containsString("Authorization")));
        mvc.perform(options(ARTALK_PROVIDERS).header("Origin", ORIGIN)
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", ORIGIN));
        mvc.perform(get(ARTALK_PROVIDERS).header("Origin", ORIGIN + ".evil.test"))
                .andExpect(status().isForbidden()).andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
        mvc.perform(options("/api/v2/auth/logout").header("Origin", "null")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden()).andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void rejectsUnknownOpenersMismatchedStateAndWrongCallbackPath() throws Exception {
        mvc.perform(get(START, "git").param("origin", "https://blog.example.evil.test"))
                .andExpect(status().isForbidden());
        mvc.perform(get(START, "git")).andExpect(status().isForbidden());
        mvc.perform(get(START, "unknown").param("origin", ORIGIN)).andExpect(status().isNotFound());
        var pending = start("git");
        mvc.perform(get(CALLBACK, "git").session(pending.session()).param("state", "invalid").param("code", "code"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(CALLBACK, "idp").session(pending.session()).param("state", pending.state()).param("code", "code"))
                .andExpect(status().isUnauthorized());
    }
}
