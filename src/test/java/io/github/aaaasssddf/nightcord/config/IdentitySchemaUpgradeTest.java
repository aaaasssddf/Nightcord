package io.github.aaaasssddf.nightcord.config;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdentitySchemaUpgradeTest {
    private final ResourceDatabasePopulator init =
            new ResourceDatabasePopulator(new ClassPathResource("db/sqlite/schema.sql"));

    private JdbcTemplate legacy(SingleConnectionDataSource data) {
        var jdbc = new JdbcTemplate(data);
        jdbc.execute("""
                CREATE TABLE users (
                    id INTEGER PRIMARY KEY AUTOINCREMENT, email VARCHAR(254) NOT NULL UNIQUE,
                    nickname VARCHAR(100) NOT NULL, website VARCHAR(2048),
                    user_role VARCHAR(16) NOT NULL DEFAULT 'USER', enabled BOOLEAN NOT NULL DEFAULT TRUE,
                    auth_version BIGINT NOT NULL DEFAULT 0, created_at BIGINT NOT NULL, updated_at BIGINT NOT NULL)
                """);
        jdbc.execute("""
                CREATE TABLE user_credentials (
                    user_id BIGINT PRIMARY KEY NOT NULL, password_hash VARCHAR(255) NOT NULL,
                    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE)
                """);
        init.execute(data);
        jdbc.update("INSERT INTO users VALUES (7,'a@example.org','Original',NULL,'ADMIN',TRUE,2,1,2)");
        jdbc.update("INSERT INTO users VALUES (9,'b@example.org','Deleted',NULL,'USER',TRUE,0,1,2)");
        jdbc.update("DELETE FROM users WHERE id=9");
        jdbc.update("INSERT INTO user_credentials VALUES (7,'legacy')");
        jdbc.update("INSERT INTO user_sessions VALUES ('old',7,2,1,2)");
        jdbc.update("INSERT INTO sites VALUES ('s','blog','Blog',1)");
        jdbc.update("INSERT INTO pages(id,site_id,external_id,created_at,updated_at) VALUES ('p','s','post',1,1)");
        jdbc.update("""
                INSERT INTO comments(id,page_id,user_id,nickname,content,created_at,updated_at)
                VALUES ('c','p',7,'Original','old',1,1)
                """);
        return jdbc;
    }

    @Test
    void keepsLegacyAuthorsAndSequenceWithoutCreatingExternalBindings() throws SQLException {
        try (var data = new SingleConnectionDataSource("jdbc:sqlite::memory:?foreign_keys=on", true)) {
            var jdbc = legacy(data);
            var upgrade = new IdentitySchemaUpgrade(data);
            upgrade.afterPropertiesSet();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM external_identities", Integer.class)).isZero();
            jdbc.update("""
                    INSERT INTO users(email,nickname,created_at,updated_at) VALUES ('a@example.org','External',3,3)
                    """);
            jdbc.update("INSERT INTO users(nickname,created_at,updated_at) VALUES ('No mail',3,3)");
            jdbc.update("INSERT INTO external_identities VALUES ('key','oauth2:github','123',10)");
            init.execute(data);
            upgrade.afterPropertiesSet();

            assertThat(jdbc.queryForObject("PRAGMA foreign_keys", Integer.class)).isOne();
            assertThat(jdbc.queryForList("PRAGMA foreign_key_check")).isEmpty();
            assertThat(jdbc.queryForObject("""
                    SELECT u.nickname FROM users u JOIN comments c ON c.user_id=u.id
                    JOIN user_sessions s ON s.user_id=u.id JOIN user_credentials p ON p.user_id=u.id
                    WHERE c.id='c' AND u.id=7 AND u.user_role='ADMIN' AND u.auth_version=2
                        AND s.token_hash='old' AND p.password_hash='legacy'
                    """, String.class)).isEqualTo("Original");
            assertThat(jdbc.queryForObject("""
                    SELECT u.nickname FROM users u JOIN external_identities e ON e.user_id=u.id
                    WHERE u.id=10 AND u.user_role='USER'
                    """, String.class)).isEqualTo("External");
        }
    }

    @Test
    void refusesToDropCustomAuthorColumnsOrTriggers() {
        for (String ddl : new String[]{"ALTER TABLE users ADD COLUMN custom INTEGER DEFAULT 5",
                "CREATE TRIGGER custom AFTER INSERT ON users BEGIN SELECT 1; END"}) {
            try (var data = new SingleConnectionDataSource("jdbc:sqlite::memory:?foreign_keys=on", true)) {
                var jdbc = legacy(data);
                jdbc.execute(ddl);
                assertThatThrownBy(new IdentitySchemaUpgrade(data)::afterPropertiesSet)
                        .isInstanceOf(SQLException.class).hasMessageContaining("custom schema");
                assertThat(jdbc.queryForObject("SELECT nickname FROM users WHERE id=7", String.class))
                        .isEqualTo("Original");
            }
        }
    }

    @Test
    void rollsBackIfForeignKeyCheckFails() {
        try (var data = new SingleConnectionDataSource("jdbc:sqlite::memory:?foreign_keys=on", true)) {
            var jdbc = legacy(data);
            jdbc.execute("PRAGMA foreign_keys = OFF");
            jdbc.update("UPDATE comments SET user_id=42 WHERE id='c'");
            jdbc.execute("PRAGMA foreign_keys = ON");
            assertThatThrownBy(new IdentitySchemaUpgrade(data)::afterPropertiesSet)
                    .isInstanceOf(SQLException.class).hasMessageContaining("Invalid reference");
            assertThat(jdbc.queryForObject("PRAGMA foreign_keys", Integer.class)).isOne();
            assertThat(jdbc.queryForObject("SELECT sql FROM sqlite_schema WHERE name='users'", String.class))
                    .contains("email VARCHAR(254) NOT NULL UNIQUE");
            assertThat(jdbc.queryForObject("SELECT user_id FROM comments WHERE id='c'", Long.class)).isEqualTo(42);
        }
    }
}
