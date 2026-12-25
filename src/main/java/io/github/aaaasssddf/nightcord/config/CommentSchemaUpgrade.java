package io.github.aaaasssddf.nightcord.config;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;

@Component
@DependsOnDatabaseInitialization
@ConditionalOnProperty(name = "spring.sql.init.mode", havingValue = "always")
public class CommentSchemaUpgrade implements InitializingBean {
    private static final String OLD_COLUMNS =
            "id,page_id,parent_id,root_id,nickname,email,website,content,status,created_at,updated_at,version";
    private static final String ADD_USER =
            "ADD COLUMN user_id BIGINT, ADD FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE SET NULL";
    private static final String ADD_FIELDS = """
            ADD COLUMN pinned BOOLEAN NOT NULL DEFAULT FALSE,
            ADD COLUMN upload_token_hash VARCHAR(64),
            ADD CONSTRAINT ck_comment_status CHECK (status IN ('PENDING','APPROVED','REJECTED','SPAM','DELETED')),
            """ + ADD_USER;
    private final DataSource dataSource;

    public CommentSchemaUpgrade(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void afterPropertiesSet() throws SQLException {
        try (var connection = dataSource.getConnection(); var sql = connection.createStatement()) {
            var columns = new HashSet<String>();
            try (var rows = sql.executeQuery("SELECT * FROM comments WHERE 1=0")) {
                var meta = rows.getMetaData();
                for (int i = 1; i <= meta.getColumnCount(); i++) columns.add(meta.getColumnName(i));
            }
            if (columns.containsAll(Set.of("pinned", "upload_token_hash", "user_id"))) return;
            String database = connection.getMetaData().getDatabaseProductName();
            if (columns.equals(Set.of((OLD_COLUMNS + ",pinned,upload_token_hash").split(",")))) {
                // 新增可为空的作者 ID，保留历史评论原有的归属，不按邮箱自动关联用户。
                String addUser = switch (database) {
                    case "SQLite" -> "ADD COLUMN user_id BIGINT REFERENCES users(id) ON DELETE SET NULL";
                    case "PostgreSQL", "MySQL" -> ADD_USER;
                    default -> throw new SQLException("Unsupported legacy database");
                };
                sql.execute("ALTER TABLE comments " + addUser);
                return;
            }
            if (!columns.equals(Set.of(OLD_COLUMNS.split(",")))) {
                throw new SQLException("Unrecognized comments table. Migrate custom columns manually.");
            }
            switch (database) {
                case "SQLite" -> upgradeSqlite(connection, sql);
                case "PostgreSQL" -> sql.execute(
                        "ALTER TABLE comments DROP CONSTRAINT comments_status_check, " + ADD_FIELDS);
                case "MySQL" -> {
                    try (var check = sql.executeQuery("""
                            SELECT CHECK_CLAUSE FROM information_schema.CHECK_CONSTRAINTS
                            WHERE CONSTRAINT_SCHEMA = DATABASE() AND CONSTRAINT_NAME = 'comments_chk_3'
                            """)) {
                        if (!check.next() || !check.getString(1).contains("status")) {
                            throw new SQLException("Unrecognized MySQL comments status constraint");
                        }
                    }
                    sql.execute("ALTER TABLE comments DROP CHECK comments_chk_3, " + ADD_FIELDS);
                }
                default -> throw new SQLException("Unsupported legacy database");
            }
        }
    }

    private void upgradeSqlite(Connection connection, Statement sql) throws SQLException {
        // SQLite 修改评论状态的 CHECK 约束时需要重建表。
        try (var custom = sql.executeQuery("""
                SELECT name FROM sqlite_schema WHERE tbl_name = 'comments'
                  AND type IN ('trigger','index') AND sql IS NOT NULL
                  AND name NOT IN ('idx_comments_page_status_time','idx_comments_page_parent',
                                   'idx_comments_page_root','idx_comments_status_time')
                """)) {
            if (custom.next()) throw new SQLException("Migrate custom SQLite index or trigger first: " + custom.getString(1));
        }
        sql.execute("PRAGMA foreign_keys = OFF");
        connection.setAutoCommit(false);
        try {
            sql.execute("CREATE TEMP TABLE nightcord_old_comments AS SELECT " + OLD_COLUMNS + " FROM comments");
            sql.execute("DROP TABLE comments");
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/sqlite/schema.sql"));
            sql.execute("INSERT INTO comments (" + OLD_COLUMNS + ") SELECT " + OLD_COLUMNS + " FROM nightcord_old_comments");
            sql.execute("DROP TABLE nightcord_old_comments");
            try (var violations = sql.executeQuery("PRAGMA foreign_key_check")) {
                if (violations.next()) throw new SQLException("Invalid reference during SQLite upgrade");
            }
            connection.commit();
        } catch (SQLException | RuntimeException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(true);
            sql.execute("PRAGMA foreign_keys = ON");
        }
    }
}
