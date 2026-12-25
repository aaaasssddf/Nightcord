package io.github.aaaasssddf.nightcord.config;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;

/** 保留已有作者，升级后不再使用邮箱作为登录标识。 */
@Component
@DependsOnDatabaseInitialization
@ConditionalOnProperty(name = "spring.sql.init.mode", havingValue = "always")
public class IdentitySchemaUpgrade implements InitializingBean {
    private static final String COLUMNS = "id,email,nickname,website,user_role,enabled,auth_version,created_at,updated_at";
    private final DataSource dataSource;

    public IdentitySchemaUpgrade(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void afterPropertiesSet() throws SQLException {
        try (var connection = dataSource.getConnection(); var sql = connection.createStatement()) {
            // PostgreSQL 会缓存结果集列的可空性，同一连接上执行 ALTER 后缓存仍可能是旧值。
            var metadata = connection.getMetaData();
            try (var columns = metadata.getColumns(connection.getCatalog(), connection.getSchema(), "users", "email")) {
                if (!columns.next()) throw unknownSchema();
                if (columns.getInt("NULLABLE") == DatabaseMetaData.columnNullable) return;
                if (columns.getInt("COLUMN_SIZE") != 254 || columns.next()) throw unknownSchema();
            }
            switch (metadata.getDatabaseProductName()) {
                case "SQLite" -> upgradeSqlite(connection, sql);
                case "PostgreSQL" -> {
                    requireEmailIndex(connection, "users_email_key");
                    sql.execute("ALTER TABLE users DROP CONSTRAINT users_email_key, ALTER COLUMN email DROP NOT NULL");
                }
                case "MySQL" -> {
                    requireEmailIndex(connection, "email");
                    sql.execute("ALTER TABLE users DROP INDEX email, MODIFY COLUMN email VARCHAR(254) NULL");
                }
                default -> throw new SQLException("Unsupported legacy database");
            }
        }
    }

    private void requireEmailIndex(Connection connection, String name) throws SQLException {
        int matches = 0;
        try (var keys = connection.getMetaData().getIndexInfo(
                connection.getCatalog(), connection.getSchema(), "users", true, false)) {
            while (keys.next()) {
                if (name.equals(keys.getString("INDEX_NAME"))) {
                    if (!"email".equals(keys.getString("COLUMN_NAME"))) throw unknownSchema();
                    matches++;
                }
            }
        }
        if (matches != 1) throw unknownSchema();
    }

    private void upgradeSqlite(Connection connection, Statement sql) throws SQLException {
        var columns = new HashSet<String>();
        try (var rows = sql.executeQuery("PRAGMA table_xinfo(users)")) {
            while (rows.next()) columns.add(rows.getString("name"));
        }
        if (!columns.equals(Set.of(COLUMNS.split(",")))) throw unknownSchema();
        try (var custom = sql.executeQuery("""
                SELECT name FROM sqlite_schema WHERE tbl_name='users'
                  AND type IN ('trigger','index') AND sql IS NOT NULL
                """)) {
            if (custom.next()) throw unknownSchema();
        }

        // SQLite 不能单独删除 UNIQUE 约束生成的隐式索引，重建表时要保留自增序列的历史最大值。
        // 即使升级前已删除编号最大的用户，也不能重复分配其 ID。
        sql.execute("PRAGMA foreign_keys = OFF");
        connection.setAutoCommit(false);
        try {
            long previousId;
            try (var rows = sql.executeQuery("SELECT COALESCE(MAX(seq), 0) FROM sqlite_sequence WHERE name='users'")) {
                rows.next();
                previousId = rows.getLong(1);
            }
            sql.execute("CREATE TEMP TABLE nightcord_old_users AS SELECT " + COLUMNS + " FROM users");
            sql.execute("DROP TABLE users");
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/sqlite/schema.sql"));
            sql.execute("INSERT INTO users (" + COLUMNS + ") SELECT " + COLUMNS + " FROM nightcord_old_users");
            sql.execute("UPDATE sqlite_sequence SET seq = max(seq, " + previousId + ") WHERE name='users'");
            sql.execute("DROP TABLE nightcord_old_users");
            try (var violations = sql.executeQuery("PRAGMA foreign_key_check")) {
                if (violations.next()) throw new SQLException("Invalid reference during SQLite author upgrade");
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

    private SQLException unknownSchema() {
        return new SQLException("Unrecognized users table. Migrate custom schema manually.");
    }
}
