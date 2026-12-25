package io.github.aaaasssddf.nightcord.config;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommentSchemaUpgradeTest {
    private JdbcTemplate legacy(SingleConnectionDataSource dataSource) {
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("""
                CREATE TABLE comments (
                    id VARCHAR(36) PRIMARY KEY, page_id VARCHAR(36), parent_id VARCHAR(36), root_id VARCHAR(36),
                    nickname VARCHAR(100), email VARCHAR(254), website VARCHAR(2048), content TEXT,
                    status VARCHAR(16) CHECK (status IN ('APPROVED','PENDING','SPAM','DELETED')),
                    created_at BIGINT, updated_at BIGINT, version BIGINT, UNIQUE(page_id, id))
                """);
        new ResourceDatabasePopulator(new ClassPathResource("db/sqlite/schema.sql")).execute(dataSource);
        jdbc.update("INSERT INTO sites VALUES ('s','blog','Blog',1)");
        jdbc.update("INSERT INTO pages(id,site_id,external_id,created_at,updated_at) VALUES ('p','s','post',1,1)");
        jdbc.update("INSERT INTO comments VALUES ('c','p',NULL,NULL,'A',NULL,NULL,'old','APPROVED',1,2,3)");
        jdbc.update("INSERT INTO comments VALUES ('r','p','c','c','B',NULL,NULL,'reply','PENDING',3,3,0)");
        jdbc.update("INSERT INTO comment_numbers(public_id,comment_id) VALUES (18,'r'),(51,'c')");
        return jdbc;
    }

    @Test
    void preservesNumbersRepliesAndVersionAcrossTwoInitializations() throws SQLException {
        try (var data = new SingleConnectionDataSource("jdbc:sqlite::memory:?foreign_keys=on", true)) {
            var jdbc = legacy(data);
            var upgrade = new CommentSchemaUpgrade(data);
            upgrade.afterPropertiesSet();
            jdbc.update("UPDATE comments SET status='REJECTED' WHERE id='r'");
            upgrade.afterPropertiesSet();
            assertThat(jdbc.queryForObject("PRAGMA foreign_keys", Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT public_id FROM comment_numbers WHERE comment_id='c'", Long.class))
                    .isEqualTo(51);
            assertThat(jdbc.queryForObject("SELECT version FROM comments WHERE id='c'", Integer.class)).isEqualTo(3);
            assertThat(jdbc.queryForObject("""
                    SELECT parent_id FROM comments WHERE id='r' AND status='REJECTED'
                      AND pinned=FALSE AND upload_token_hash IS NULL AND user_id IS NULL
                    """, String.class)).isEqualTo("c");
        }
    }

    @Test
    void addsNullableAccountWithoutClaimingImportedCommentsOrChangingModeration() throws SQLException {
        try (var data = new SingleConnectionDataSource("jdbc:sqlite::memory:?foreign_keys=on", true)) {
            var jdbc = legacy(data);
            jdbc.execute("ALTER TABLE comments ADD COLUMN pinned BOOLEAN NOT NULL DEFAULT FALSE");
            jdbc.execute("ALTER TABLE comments ADD COLUMN upload_token_hash VARCHAR(64)");
            jdbc.update("UPDATE comments SET pinned=TRUE, email='a@example.org' WHERE id='c'");
            jdbc.update("UPDATE comments SET upload_token_hash='upload' WHERE id='r'");
            jdbc.update("INSERT INTO attachments VALUES ('file','r','a.png','image/png',10,3)");
            jdbc.update("INSERT INTO comment_imports VALUES ('s','blog','1','c','fingerprint')");

            var upgrade = new CommentSchemaUpgrade(data);
            upgrade.afterPropertiesSet();
            jdbc.update("""
                    INSERT INTO users(email,nickname,created_at,updated_at)
                    VALUES ('a@example.org','A',4,4)
                    """);
            assertThatThrownBy(() -> jdbc.update("UPDATE comments SET user_id=99 WHERE id='r'"))
                    .isInstanceOf(DataAccessException.class);
            jdbc.update("UPDATE comments SET user_id=(SELECT id FROM users) WHERE id='r'");
            new ResourceDatabasePopulator(new ClassPathResource("db/sqlite/schema.sql")).execute(data);
            upgrade.afterPropertiesSet();

            assertThat(jdbc.queryForObject("""
                    SELECT n.public_id FROM comments c
                    JOIN comment_numbers n ON n.comment_id=c.id
                    JOIN comment_imports i ON i.comment_id=c.id
                    WHERE c.id='c' AND c.pinned=TRUE AND c.user_id IS NULL AND c.version=3
                    """, Long.class)).isEqualTo(51);
            assertThat(jdbc.queryForObject("""
                    SELECT u.email FROM comments c JOIN users u ON u.id=c.user_id
                    JOIN attachments a ON a.comment_id=c.id
                    WHERE c.id='r' AND c.parent_id='c' AND c.upload_token_hash='upload'
                    """, String.class)).isEqualTo("a@example.org");
            jdbc.update("DELETE FROM users");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM comments WHERE user_id IS NULL", Integer.class))
                    .isEqualTo(2);
        }
    }

    @Test
    void refusesToRebuildLegacyTablesWithCustomColumns() {
        try (var data = new SingleConnectionDataSource("jdbc:sqlite::memory:?foreign_keys=on", true)) {
            var jdbc = legacy(data);
            jdbc.execute("ALTER TABLE comments ADD COLUMN custom_id INTEGER DEFAULT 27");
            assertThatThrownBy(new CommentSchemaUpgrade(data)::afterPropertiesSet)
                    .isInstanceOf(SQLException.class).hasMessageContaining("custom columns");
            assertThat(jdbc.queryForObject("SELECT custom_id FROM comments WHERE id='c'", Integer.class))
                    .isEqualTo(27);
        }
    }

    @Test
    void rollsBackRebuildIfALegacyReferenceIsBroken() {
        try (var data = new SingleConnectionDataSource("jdbc:sqlite::memory:?foreign_keys=on", true)) {
            var jdbc = legacy(data);
            jdbc.update("UPDATE comments SET parent_id='missing' WHERE id='r'");
            assertThatThrownBy(new CommentSchemaUpgrade(data)::afterPropertiesSet).isInstanceOf(SQLException.class);
            assertThat(jdbc.queryForObject("PRAGMA foreign_keys", Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM comment_numbers", Integer.class)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT parent_id FROM comments WHERE id='r'", String.class)).isEqualTo("missing");
        }
    }
}
