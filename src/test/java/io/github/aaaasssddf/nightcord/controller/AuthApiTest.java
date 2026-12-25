package io.github.aaaasssddf.nightcord.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.aaaasssddf.nightcord.service.AuthService;
import io.github.aaaasssddf.nightcord.service.SessionService;
import io.github.aaaasssddf.nightcord.util.OpaqueTokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class AuthApiTest {
    private static final String AUTH = "Authorization";
    private static final String EMAIL = "alice@example.test";
    private static final String ADMIN_USERS = "/api/admin/users";
    private static final String ME = "/api/auth/me";
    @Autowired AuthService auth;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    private SessionService.Login login() {
        var principal = new DefaultOAuth2User(List.of(), Map.of(
                "id", 12345, "name", "Alice", "email", EMAIL, "email_verified", true,
                "role", "ADMIN", "enabled", false), "id");
        return auth.login(new OAuth2AuthenticationToken(principal, List.of(), "github"));
    }

    private String bearer(SessionService.Login session) {
        return "Bearer " + session.token();
    }

    private ResultActions access(long id, String body) throws Exception {
        return mvc.perform(patch(ADMIN_USERS + "/{id}", id)
                .with(httpBasic("test-admin", "test-only-not-for-deployment"))
                .contentType("application/json").content(body));
    }

    private void unauthorized(String header) throws Exception {
        mvc.perform(get(ME).header(AUTH, header)).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"));
    }

    @Test
    void createsOnlyRegularUsersAndStoresOnlyTokenHashes() throws Exception {
        var session = login();
        var user = session.user();
        assertThat(user.email()).isEqualTo(EMAIL);
        assertThat(user.nickname()).isEqualTo("Alice");
        assertThat(user.role()).isEqualTo("USER");
        assertThat(user.enabled()).isTrue();
        assertThat(session.expiresAt()).isGreaterThan(System.currentTimeMillis());
        assertThat(session.token()).hasSize(43);
        assertThat(jdbc.queryForObject("SELECT token_hash FROM user_sessions", String.class))
                .hasSize(64).isEqualTo(OpaqueTokens.hash(session.token()));
        assertThat(jdbc.queryForObject("SELECT user_id FROM external_identities", Long.class)).isEqualTo(user.id());

        mvc.perform(get(ME).header(AUTH, bearer(session))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.id").value(user.id())).andExpect(jsonPath("$.email").value(EMAIL))
                .andExpect(jsonPath("$.token").doesNotExist()).andExpect(jsonPath("$.passwordHash").doesNotExist());
        assertThat(login().user().id()).isEqualTo(user.id());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Long.class)).isOne();
        mvc.perform(get(ADMIN_USERS).header(AUTH, bearer(session))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/comments").header(AUTH, bearer(session))).andExpect(status().isForbidden());
    }

    @Test
    void foreignEmailCannotInheritLegacyAdminRoleOrReviveLegacyTokens() throws Exception {
        jdbc.update("""
                INSERT INTO users(email, nickname, user_role, created_at, updated_at)
                VALUES (?, 'Former local admin', 'ADMIN', 1, 1)
                """, EMAIL);
        long oldId = jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, EMAIL);
        String token = OpaqueTokens.generate();
        jdbc.update("""
                INSERT INTO user_sessions(token_hash, user_id, auth_version, created_at, expires_at)
                VALUES (?, ?, 0, 1, ?)
                """, OpaqueTokens.hash(token), oldId, System.currentTimeMillis() + 60000);
        unauthorized("Bearer " + token);
        var external = login();
        assertThat(external.user().id()).isNotEqualTo(oldId);
        assertThat(external.user().role()).isEqualTo("USER");
        unauthorized("Bearer " + token);
        mvc.perform(get(ADMIN_USERS).header(AUTH, "Bearer " + token)).andExpect(status().isUnauthorized());
        mvc.perform(get(ADMIN_USERS).header(AUTH, bearer(external))).andExpect(status().isForbidden());
    }

    @Test
    void uploadTokenIsNotALoginAndSessionCannotReplaceAnUploadGrant() throws Exception {
        var session = login();
        var submitted = mvc.perform(post("/api/sites/blog/pages/grants/comments")
                        .header(AUTH, bearer(session)).contentType("application/json").content("{\"content\":\"photo\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse();
        var draft = mapper.readTree(submitted.getContentAsByteArray());
        unauthorized("Bearer " + draft.required("uploadToken").asText());
        mvc.perform(multipart("/api/comments/{id}/attachments", draft.get("id").asText())
                        .file(new MockMultipartFile("file", "picture.png", "image/png", new byte[]{1}))
                        .header("X-Upload-Token", session.token()))
                .andExpect(status().isForbidden());
    }

    @Test
    void separatesLegacyAdminAndUserSessionsAndHonorsCors() throws Exception {
        mvc.perform(get(ME)).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"));
        mvc.perform(get(ME).with(httpBasic("test-admin", "test-only-not-for-deployment")))
                .andExpect(status().isForbidden());
        mvc.perform(get(ADMIN_USERS)).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", containsString("Basic")));
        mvc.perform(get("/admin/index.html").accept("text/html")).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", containsString("Basic")));
        mvc.perform(options(ME).header("Origin", "https://blog.example")
                        .header("Access-Control-Request-Method", "PUT")
                        .header("Access-Control-Request-Headers", "authorization,content-type"))
                .andExpect(status().isOk());
        mvc.perform(options(ME).header("Origin", "https://other.example")
                .header("Access-Control-Request-Method", "GET")).andExpect(status().isForbidden());
        mvc.perform(options(ADMIN_USERS).header("Origin", "https://blog.example")
                .header("Access-Control-Request-Method", "GET")).andExpect(status().isForbidden());
    }

    @Test
    void noProviderConfiguredExposesOnlyGuestModeAndNoPasswordEndpoints() throws Exception {
        mvc.perform(get("/api/auth/providers").header("Origin", "https://blog.example"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://blog.example"))
                .andExpect(content().json("[]"));
        String credentials = """
                {"email":"alice@example.test","nickname":"Alice","password":"a-test-passphrase",
                 "currentPassword":"a-test-passphrase","newPassword":"different-test-passphrase"}
                """;
        var previousRoutes = List.of("/api/auth/register", "/api/auth/login", "/api/auth/password");
        for (String path : previousRoutes) {
            mvc.perform(post(path).contentType("application/json").content(credentials))
                    .andExpect(status().is4xxClientError());
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_sessions", Long.class)).isZero();
        var session = login();
        for (String path : previousRoutes) {
            mvc.perform(post(path).header(AUTH, bearer(session)).contentType("application/json").content(credentials))
                    .andExpect(status().is4xxClientError())
                    .andExpect(result -> assertThat(result.getHandler() instanceof HandlerMethod).isFalse());
        }
        mvc.perform(get(ME).header(AUTH, bearer(session))).andExpect(status().isOk());
    }

    @Test
    void rejectsExpiredOrMalformedSessionsEvenOnGuestRoutes() throws Exception {
        var expired = bearer(login());
        jdbc.update("UPDATE user_sessions SET expires_at = 1");
        for (String header : new String[]{expired, "Bearer", "beARer bad", "Bearer " + "a".repeat(43)}) {
            unauthorized(header);
            mvc.perform(post("/api/sites/blog/pages/expired/comments").header(AUTH, header)
                    .contentType("application/json").content("{\"nickname\":\"Guest\",\"content\":\"test\"}"))
                    .andExpect(status().isUnauthorized());
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM comments", Long.class)).isZero();
    }

    @Test
    void profileChangesSurviveNewSignInsAndLogoutCanRevokeOneOrAllSessions() throws Exception {
        var first = bearer(login());
        var second = bearer(login());
        assertThat(first).isNotEqualTo(second);
        mvc.perform(put(ME).header(AUTH, first).contentType("application/json")
                .content("{\"nickname\":\" \"}")).andExpect(status().isBadRequest());
        mvc.perform(put(ME).header(AUTH, first).contentType("application/json")
                .content("{\"nickname\":\"Alice\",\"website\":\"file:///tmp\"}")).andExpect(status().isBadRequest());
        mvc.perform(put(ME).header(AUTH, first).contentType("application/json").content("""
                {"nickname":" Alice 2 ","website":"https://example.test/blog","email":"other@example.org","role":"ADMIN"}
                """)).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.email").value(EMAIL)).andExpect(jsonPath("$.nickname").value("Alice 2"));
        mvc.perform(get(ME).header(AUTH, second)).andExpect(jsonPath("$.website").value("https://example.test/blog"));
        mvc.perform(post("/api/auth/logout").header(AUTH, first)).andExpect(status().isNoContent());
        unauthorized(first);
        mvc.perform(get(ME).header(AUTH, second)).andExpect(status().isOk());
        var third = login();
        assertThat(third.user().nickname()).isEqualTo("Alice 2");
        assertThat(third.user().website()).isEqualTo("https://example.test/blog");
        mvc.perform(post("/api/auth/logout-all").header(AUTH, second)).andExpect(status().isNoContent());
        unauthorized(second);
        unauthorized(bearer(third));
    }

    @Test
    void missingAccountsReturnTheSameErrorForAccessAndSessionChanges() throws Exception {
        access(Long.MAX_VALUE, "{\"enabled\":false}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("User not found"));
        mvc.perform(delete(ADMIN_USERS + "/{id}/sessions", Long.MAX_VALUE)
                        .with(httpBasic("test-admin", "test-only-not-for-deployment")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("User not found"));
    }

    @Test
    void accessChangesRevokeSessionsAndDisabledUsersCannotLogIn() throws Exception {
        var original = login();
        long id = original.user().id();
        access(id, "{}").andExpect(status().isBadRequest());
        access(id, "{\"role\":\"OPERATOR\"}").andExpect(status().isBadRequest());
        access(id, "{\"role\":\"ADMIN\"}").andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ADMIN"));
        unauthorized(bearer(original));
        var admin = bearer(login());
        mvc.perform(get(ADMIN_USERS).header(AUTH, admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].role").value("ADMIN"))
                .andExpect(content().string(not(containsString("password"))))
                .andExpect(content().string(not(containsString("token"))));
        mvc.perform(patch(ADMIN_USERS + "/{id}", id).header(AUTH, admin).contentType("application/json")
                .content("{\"enabled\":false}")).andExpect(status().isForbidden());
        mvc.perform(delete(ADMIN_USERS + "/{id}/sessions", id).header(AUTH, admin)).andExpect(status().isNoContent());
        unauthorized(admin);
        var other = bearer(login());
        access(id, "{\"enabled\":false,\"role\":\"USER\"}").andExpect(status().isOk());
        unauthorized(other);
        assertThatThrownBy(this::login).isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        access(id, "{\"enabled\":true}").andExpect(status().isOk());
        unauthorized(other);
        var restored = login();
        assertThat(restored.user().id()).isEqualTo(id);
        assertThat(restored.user().role()).isEqualTo("USER");
    }
}
