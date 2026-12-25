package io.github.aaaasssddf.nightcord.repository;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import io.github.aaaasssddf.nightcord.config.MybatisPlusConfig;
import io.github.aaaasssddf.nightcord.mapper.PageViewMapper;
import org.apache.ibatis.builder.BuilderException;
import org.apache.ibatis.mapping.ParameterMapping;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PageViewDialectTest {
    private MybatisConfiguration configuration(String product) throws SQLException {
        // 只替换 JDBC 元数据，使用实际的产品名解析器和 MyBatis 映射构建过程。
        var source = mock(DataSource.class);
        var connection = mock(Connection.class);
        var metadata = mock(DatabaseMetaData.class);
        when(source.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getDatabaseProductName()).thenReturn(product);

        var config = new MybatisConfiguration();
        config.setDatabaseId(new MybatisPlusConfig().databaseIdProvider().getDatabaseId(source));
        config.addMapper(PageViewMapper.class);
        return config;
    }

    @ParameterizedTest
    @ValueSource(strings = {"SQLite", "PostgreSQL", "MySQL"})
    void selectsAtomicIncrementByDatabaseProduct(String product) throws SQLException {
        var statement = configuration(product).getMappedStatement(PageViewMapper.class.getName() + ".increment");
        assertThat(statement.getDatabaseId()).isEqualTo(product);
        var sql = statement.getBoundSql(Map.of("siteKey", "Blog", "articleId", "/post/"));
        String update = product.equals("MySQL") ? "ON DUPLICATE KEY UPDATE pv = pv + 1"
                : "ON CONFLICT (site_key, article_id) DO UPDATE SET pv = page_views.pv + 1";
        assertThat(sql.getSql()).isEqualToNormalizingWhitespace(
                "INSERT INTO page_views (site_key, article_id, pv) VALUES (?, ?, 1) " + update);
        assertThat(sql.getParameterMappings()).extracting(ParameterMapping::getProperty)
                .containsExactly("siteKey", "articleId");
    }

    @Test
    void rejectsUnknownProductWhenRegisteringMapper() {
        assertThatThrownBy(() -> configuration("H2"))
                .isInstanceOf(BuilderException.class)
                .hasMessageContaining("H2")
                .hasMessageContaining("increment");
    }
}
