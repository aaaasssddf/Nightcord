package io.github.aaaasssddf.nightcord.controller;

import io.github.aaaasssddf.nightcord.service.AuthService;
import io.github.aaaasssddf.nightcord.service.SessionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class CommentIdentityTest {
    private static final String NATIVE = "/api/sites/Twilight/pages/identity/comments";
    private static final String EMAIL = "profile@example.org";

    @Autowired MockMvc mvc;
    @Autowired AuthService authentication;
    @Autowired JdbcTemplate jdbc;

    private SessionService.Login login() throws Exception {
        var principal = new DefaultOAuth2User(List.of(), Map.of(
                "id", 54, "name", "Alice", "email", EMAIL, "email_verified", true), "id");
        var session = authentication.login(new OAuth2AuthenticationToken(principal, List.of(), "github"));
        mvc.perform(put("/api/auth/me").header("Authorization", "Bearer " + session.token())
                        .contentType("application/json").content("""
                                {"nickname":"Alice","website":"https://blog.example.org"}
                                """))
                .andExpect(status().isOk());
        return session;
    }

    private ResultActions submit(String path, String authorization, String body) throws Exception {
        return mvc.perform(post(path).header("Authorization", authorization)
                        .contentType("application/json").content(body))
                .andExpect(content().string(not(containsString(EMAIL))));
    }

    @Test
    void usesOneProfileForEveryProtocolAndKeepsEmailPrivate() throws Exception {
        var session = login();
        long id = session.user().id();
        String auth = "Bearer " + session.token();
        mvc.perform(get("/api/v2/user").header("Authorization", auth))
                .andExpect(jsonPath("$.is_login").value(true))
                .andExpect(jsonPath("$.user.auth_provider").value("github"))
                .andExpect(jsonPath("$.user.id").value(id)).andExpect(jsonPath("$.user.email").value(EMAIL))
                .andExpect(jsonPath("$.user.name").value("Alice")).andExpect(jsonPath("$.user.is_admin").value(false));
        submit(NATIVE, auth, """
                {"content":"native","userId":9999,"nickname":"Bob","email":"bad","website":"https://other.org"}
                """).andExpect(status().isCreated()).andExpect(jsonPath("$.nickname").value("Alice"))
                .andExpect(jsonPath("$.userId").value(id));
        submit("/api/v2/comments", auth, """
                {"page_key":"identity","content":"artalk","user_id":9999,"auth_provider":"google"}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.user_id").value(id))
                .andExpect(jsonPath("$.auth_provider").value("github"))
                .andExpect(jsonPath("$.is_verified").value(false));
        submit("/waline/Twilight/api/comment", auth, """
                {"url":"identity","comment":"waline","nick":"Bob"}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.data.nick").value("Alice"));
        submit("/api/twikoo", auth, """
                {"event":"COMMENT_SUBMIT","url":"identity","comment":"twikoo"}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.id").exists());
        var ids = jdbc.queryForList("""
                SELECT id FROM comments WHERE user_id=? AND nickname='Alice' AND email=?
                    AND website='https://blog.example.org' AND status='PENDING'
                """, String.class, id, EMAIL);
        assertThat(ids).hasSize(4);
        for (String comment : ids) {
            mvc.perform(patch("/api/admin/comments/{id}/approve", comment).with(user("admin").roles("ADMIN")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.userId").value(id));
        }
        mvc.perform(get(NATIVE)).andExpect(jsonPath("$[0].userId").value(id))
                .andExpect(content().string(not(containsString("oauth2:github"))))
                .andExpect(content().string(not(containsString(EMAIL))));
        mvc.perform(get("/api/v2/comments?page_key=identity")).andExpect(jsonPath("$.count").value(4))
                .andExpect(jsonPath("$.comments[0].user_id").value(id))
                .andExpect(jsonPath("$.comments[0].auth_provider").value("github"))
                .andExpect(content().string(not(containsString("oauth2:github"))))
                .andExpect(content().string(not(containsString(EMAIL))));
        mvc.perform(get("/api/comment?path=identity")).andExpect(jsonPath("$.data.count").value(4))
                .andExpect(content().string(not(containsString(EMAIL))));
        mvc.perform(post("/api/twikoo").contentType("application/json").content("""
                {"event":"COMMENT_GET","url":"identity"}
                """)).andExpect(jsonPath("$.count").value(4)).andExpect(content().string(not(containsString(EMAIL))));
        mvc.perform(get("/api/v2/user")).andExpect(jsonPath("$.is_login").value(false))
                .andExpect(jsonPath("$.user").doesNotExist());
    }

    @Test
    void neverClaimsMatchingGuestOrImportedComments() throws Exception {
        mvc.perform(post("/api/admin/imports/comments").with(user("admin").roles("ADMIN"))
                        .contentType("application/json").content("""
                {"siteKey":"Twilight","comments":[{"externalId":"old","articleId":"identity","nickname":"Alice",
                 "email":"profile@example.org","content":"archived","status":"APPROVED"}]}
                """)).andExpect(status().isOk()).andExpect(jsonPath("$.imported").value(1));
        var session = login();
        mvc.perform(post(NATIVE).contentType("application/json").content("""
                {"content":"guest","nickname":"Guest","email":"profile@example.org","userId":%d}
                """.formatted(session.user().id())))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.userId").doesNotExist())
                .andExpect(jsonPath("$.nickname").value("Guest"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM comments WHERE email=? AND user_id IS NULL",
                Integer.class, EMAIL)).isEqualTo(2);
        mvc.perform(get("/api/v2/comments?page_key=identity"))
                .andExpect(jsonPath("$.comments[0].user_id").value(0))
                .andExpect(jsonPath("$.comments[0].auth_provider").value("unknown"));
    }

    @Test
    void artalkReplyAndItsParentHaveIndependentServerSideBadges() throws Exception {
        String bearer = "Bearer " + login().token();
        mvc.perform(post("/api/v2/comments").contentType("application/json").content("""
                {"page_key":"badges","name":"Alice","content":"Guest parent","auth_provider":"github","user_id":42}
                """)).andExpect(status().isOk()).andExpect(jsonPath("$.auth_provider").value("guest"));
        String parentId = jdbc.queryForObject("SELECT id FROM comments WHERE content='Guest parent'", String.class);
        mvc.perform(patch("/api/admin/comments/{id}/approve", parentId).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk());
        Long parent = jdbc.queryForObject("SELECT public_id FROM comment_numbers WHERE comment_id=?", Long.class, parentId);
        submit("/api/v2/comments", bearer, """
                {"page_key":"badges","rid":%d,"content":"Member reply"}
                """.formatted(parent)).andExpect(jsonPath("$.auth_provider").value("github"));
        String replyId = jdbc.queryForObject("SELECT id FROM comments WHERE content='Member reply'", String.class);
        mvc.perform(patch("/api/admin/comments/{id}/approve", replyId).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk());
        Long reply = jdbc.queryForObject("SELECT public_id FROM comment_numbers WHERE comment_id=?", Long.class, replyId);
        mvc.perform(get("/api/v2/comments/{id}", reply)).andExpect(status().isOk())
                .andExpect(jsonPath("$.comment.auth_provider").value("github"))
                .andExpect(jsonPath("$.reply_comment.auth_provider").value("guest"));
        mvc.perform(get("/api/v2/comments?page_key=badges")).andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.comments[0].auth_provider").value("guest"))
                .andExpect(jsonPath("$.comments[1].auth_provider").value("github"));
    }

    @Test
    void supportsCommentersWhoseProviderDoesNotShareAnEmail() throws Exception {
        var principal = new DefaultOAuth2User(List.of(), Map.of("id", 55, "name", "Reader"), "id");
        var session = authentication.login(new OAuth2AuthenticationToken(principal, List.of(), "github"));
        assertThat(session.user().email()).isNull();
        var bearer = "Bearer " + session.token();
        mvc.perform(get("/api/v2/user").header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.is_login").value(true))
                .andExpect(jsonPath("$.user.id").value(session.user().id()))
                .andExpect(jsonPath("$.user.name").value("Reader"));
        submit(NATIVE, bearer, """
                {"content":"No email was needed","email":"forged@example.org","nickname":"Other"}
                """).andExpect(status().isCreated()).andExpect(jsonPath("$.nickname").value("Reader"))
                .andExpect(jsonPath("$.userId").value(session.user().id()));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM comments WHERE user_id=? AND email IS NULL",
                Integer.class, session.user().id())).isOne();
    }

    @Test
    void artalkGuestInstallationDoesNotAdvertiseUnconfiguredSignInMethods() throws Exception {
        mvc.perform(get("/api/v2/conf")).andExpect(status().isOk())
                .andExpect(jsonPath("$.frontend_conf.pluginURLs[0]").value("/artalk/nightcord-session.js"))
                .andExpect(jsonPath("$.frontend_conf.pluginURLs[1]").doesNotExist());
        mvc.perform(get("/api/v2/conf/auth/providers")).andExpect(status().isOk())
                .andExpect(jsonPath("$.anonymous").value(true)).andExpect(jsonPath("$.providers").isEmpty());
        mvc.perform(get("/api/v2/user/status")).andExpect(jsonPath("$.is_login").value(false))
                .andExpect(jsonPath("$.auth_provider").value("guest"))
                .andExpect(jsonPath("$.is_admin").value(false));
        mvc.perform(get("/api/v2/auth/merge")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v2/user")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v2/auth/logout")).andExpect(status().isUnauthorized());
    }

    @Test
    void artalkProfileEditsApplyOnlyToTheCurrentAccountAndCannotChangeItsIdentity() throws Exception {
        var session = login();
        String auth = "Bearer " + session.token();
        mvc.perform(post("/api/v2/user").header("Authorization", auth).contentType("application/json").content("""
                {"name":"Reader","link":"https://new.example.org","id":10000,"is_admin":true}
                """)).andExpect(status().isOk()).andExpect(jsonPath("$.user.id").value(session.user().id()))
                .andExpect(jsonPath("$.user.name").value("Reader")).andExpect(jsonPath("$.user.is_admin").value(false));
        mvc.perform(post("/api/v2/user").header("Authorization", auth).contentType("application/json").content("""
                {"name":"Other","email":"different@example.org"}
                """)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v2/user").header("Authorization", auth).contentType("application/json").content("""
                {"name":"Other","link":"javascript:alert(1)"}
                """)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/auth/me").header("Authorization", auth))
                .andExpect(jsonPath("$.nickname").value("Reader")).andExpect(jsonPath("$.email").value(EMAIL))
                .andExpect(jsonPath("$.website").value("https://new.example.org"));
    }

    @Test
    void artalkCanRecoverFromExpiredSessionsWithoutResubmittingAsGuest() throws Exception {
        String auth = "Bearer " + login().token();
        mvc.perform(post("/api/v2/auth/logout").header("Authorization", auth)).andExpect(status().isNoContent());
        mvc.perform(get("/api/v2/conf").header("Authorization", auth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.frontend_conf.pluginURLs[0]").value("/artalk/nightcord-session.js"));
        mvc.perform(get("/api/v2/conf/auth/providers").header("Authorization", auth)).andExpect(status().isOk());
        mvc.perform(get("/api/v2/user").header("Authorization", auth)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.nightcord_session_expired").value(true)).andExpect(jsonPath("$.can_retry").value(true));
        submit("/api/v2/comments", auth, """
                {"page_key":"expired", "name":"Guest", "content":"Unsent draft"}
                """).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.nightcord_session_expired").value(true))
                .andExpect(jsonPath("$.can_retry").value(false));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM comments WHERE content='Unsent draft'", Integer.class)).isZero();
    }

    @Test
    void stillValidatesGuestsAndSignedInContent() throws Exception {
        String auth = "Bearer " + login().token();
        submit(NATIVE, auth, "{\"content\":\" \"}").andExpect(status().isBadRequest());
        mvc.perform(post(NATIVE).contentType("application/json").content("{\"content\":\"missing nickname\"}"))
                .andExpect(status().isBadRequest());
        submit("/api/comment", auth, "{\"url\":\"identity\",\"comment\":\" \"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errno").value(400));
        submit("/api/twikoo", auth, """
                {"event":"COMMENT_SUBMIT","url":"identity","comment":" "}
                """).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }
}
