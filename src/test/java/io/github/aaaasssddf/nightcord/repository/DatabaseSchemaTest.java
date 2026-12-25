package io.github.aaaasssddf.nightcord.repository;

import io.github.aaaasssddf.nightcord.exception.AccountNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class DatabaseSchemaTest {
    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    MockMvc mvc;

    @Test
    @Transactional
    void accountLookupReportsMissingUserWithoutHttp(@Autowired AccountProfileRepository profiles,
                                                   @Autowired IdentityRepository identities) {
        assertThatThrownBy(() -> profiles.get(Long.MAX_VALUE)).isInstanceOf(AccountNotFoundException.class);
        assertThatThrownBy(() -> identities.get(Long.MAX_VALUE)).isInstanceOf(AccountNotFoundException.class);
    }

    @Test
    @Transactional
    void uploadTokensAndCommentLocksRespectCommentState(@Autowired UploadTokenRepository tokens,
                                                        @Autowired CommentWriteLock locks,
                                                        @Autowired AttachmentRepository attachments) {
        jdbc.update("INSERT INTO sites(id, site_key, name, created_at) VALUES ('s', 'blog', 'Site', 1)");
        jdbc.update("INSERT INTO pages(id, site_id, external_id, created_at, updated_at) VALUES ('p','s','post',1,1)");
        jdbc.update("""
                INSERT INTO comments(id, page_id, nickname, content, created_at, updated_at)
                VALUES ('c1','p','Guest','A',10,10), ('c2','p','Guest','B',20,20)
                """);
        assertThat(tokens.storeUploadHashIfPending("c1", "first")).isTrue();
        assertThat(tokens.storeUploadHashIfPending("c1", "second")).isFalse();
        assertThat(tokens.findPendingUploadHash("c1", 10)).contains("first");
        assertThat(tokens.findPendingUploadHash("c1", 11)).isEmpty();

        assertThat(locks.lockComment("missing")).isFalse();
        assertThat(locks.lockComment("c2")).isTrue();
        assertThat(tokens.storeUploadHashIfPending("c2", "late")).isFalse();
        assertThat(jdbc.queryForObject("SELECT version FROM comments WHERE id='c2'", Long.class)).isOne();
        assertThat(attachments.count("c2")).isZero();
    }

    @Test
    @Transactional
    void enforcesArticleIdentityAndSamePageReplies() {
        assertThat(jdbc.queryForObject("PRAGMA foreign_keys", Integer.class)).isEqualTo(1);
        jdbc.update("INSERT INTO sites(id, site_key, name, created_at) VALUES ('s', 'blog', 'Blog', 1)");
        jdbc.update("INSERT INTO pages(id, site_id, external_id, created_at, updated_at) VALUES ('p1', 's', 'article-1', 1, 1)");
        jdbc.update("INSERT INTO pages(id, site_id, external_id, created_at, updated_at) VALUES ('p2', 's', 'article-2', 1, 1)");
        jdbc.update("INSERT INTO comments(id, page_id, nickname, content, created_at, updated_at) VALUES ('c1', 'p1', 'Guest', 'Root', 1, 1)");
        jdbc.update("INSERT INTO comments(id, page_id, parent_id, root_id, nickname, content, created_at, updated_at) VALUES ('c2', 'p1', 'c1', 'c1', 'Guest', 'Reply', 1, 1)");
        assertThat(jdbc.queryForObject("SELECT status FROM comments WHERE id = 'c1'", String.class)).isEqualTo("PENDING");

        assertThatThrownBy(() -> jdbc.update("INSERT INTO pages(id, site_id, external_id, created_at, updated_at) VALUES ('duplicate', 's', 'article-1', 1, 1)"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO comments(id, page_id, parent_id, root_id, nickname, content, created_at, updated_at) VALUES ('cross', 'p2', 'c1', 'c1', 'Guest', 'Invalid', 1, 1)"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE comments SET status = 'INVALID' WHERE id = 'c1'"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM comments WHERE id = 'c1'"))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    @Transactional
    void backfillsNumbersForExistingCommentsOnce() {
        jdbc.update("INSERT INTO sites(id, site_key, name, created_at) VALUES ('s', 'blog', 'Blog', 1)");
        jdbc.update("INSERT INTO pages(id, site_id, external_id, created_at, updated_at) VALUES ('p', 's', 'post', 1, 1)");
        jdbc.update("INSERT INTO comments(id, page_id, nickname, content, created_at, updated_at) VALUES ('old', 'p', 'User', 'Hi', 1, 1)");
        var init = new ResourceDatabasePopulator(new ClassPathResource("db/sqlite/schema.sql"));
        init.execute(jdbc.getDataSource());
        String query = "SELECT public_id FROM comment_numbers WHERE comment_id = 'old'";
        Long first = jdbc.queryForObject(query, Long.class);
        assertThat(first).isPositive();
        init.execute(jdbc.getDataSource());
        assertThat(jdbc.queryForObject(query, Long.class)).isEqualTo(first);
    }

    @Test
    @Transactional
    void usesExternalIdentitiesAndDoesNotRequireUniqueEmailAddresses() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sqlite_schema WHERE name='user_credentials'",
                Integer.class)).isZero();
        String create = "INSERT INTO users(email,nickname,created_at,updated_at) VALUES ('db@example.org','A',1,1)";
        jdbc.update(create);
        Long id = jdbc.queryForObject("""
                SELECT id FROM users WHERE email='db@example.org'
                  AND user_role='USER' AND enabled=TRUE AND auth_version=0
                """, Long.class);
        assertThat(id).isPositive();
        jdbc.update(create);
        jdbc.update("INSERT INTO users(nickname,created_at,updated_at) VALUES ('No email',1,1)");
        Long other = jdbc.queryForObject("SELECT id FROM users WHERE email IS NULL AND nickname='No email'", Long.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE users SET user_role='UNKNOWN' WHERE id=?", id))
                .isInstanceOf(DataAccessException.class);
        String identify = "INSERT INTO external_identities(identity_key,issuer,subject,user_id) VALUES (?,?,?,?)";
        jdbc.update(identify, "first", "oauth2:github", "42", id);
        assertThatThrownBy(() -> jdbc.update(identify, "first", "oauth2:github", "42", other))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update(identify, "second", "https://issuer.example", "42", id))
                .isInstanceOf(DataAccessException.class);
        jdbc.update(identify, "second", "https://issuer.example", "42", other);
        jdbc.update("""
                INSERT INTO user_sessions(token_hash,user_id,auth_version,created_at,expires_at)
                VALUES ('digest',?,0,1,2)
                """, id);
        jdbc.update("DELETE FROM users WHERE id=?", id);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM external_identities WHERE user_id=?", Integer.class, id))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM external_identities WHERE user_id=?", Integer.class, other))
                .isOne();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_sessions WHERE user_id=?", Integer.class, id))
                .isZero();
    }

    @Test
    void exposesOnlyHealthWithoutAuthentication() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/api/admin/comments")).andExpect(status().isUnauthorized());
    }
}

