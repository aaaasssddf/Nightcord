package com.nightcord.filter;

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
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class ExternalLoginFlowTest {
    private static final String ORIGIN = "https://blog.example";
    private static final String ISSUER = "https://id.example.test";
    private static final String START = "/oauth2/authorization/{id}";
    private static final String CALLBACK = "/login/oauth2/code/{id}";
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
        var result = mvc.perform(get(START, id).param("origin", ORIGIN)).andExpect(status().is3xxRedirection()).andReturn();
        var redirect = UriComponentsBuilder.fromUriString(result.getResponse().getRedirectedUrl()).build().getQueryParams();
        assertThat(redirect.getFirst("code_challenge_method")).isEqualTo("S256");
        nonce = redirect.getFirst("nonce");
        if ("idp".equals(id)) assertThat(nonce).isNotBlank();
        return new Pending((MockHttpSession) result.getRequest().getSession(false),
                URLDecoder.decode(redirect.getFirst("state"), StandardCharsets.UTF_8));
    }

    private long signIn(String id, String code, String nickname) throws Exception {
        var pending = start(id);
        var result = mvc.perform(get(CALLBACK, id).session(pending.session())
                        .param("state", pending.state()).param("code", code)
                        .param("origin", "https://untrusted.example"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().string("Content-Security-Policy", containsString("script-src 'nonce-")))
                .andReturn().getResponse().getContentAsString();
        assertThat(result).contains("nightcord:login", ORIGIN)
                .doesNotContain("untrusted.example", "upstream-only", "local-client-secret");
        assertThat(exchangeBody).contains("code_verifier=");
        assertThat(pending.session().isInvalid()).isTrue();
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
