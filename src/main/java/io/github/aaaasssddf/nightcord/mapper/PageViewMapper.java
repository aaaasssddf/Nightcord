package io.github.aaaasssddf.nightcord.mapper;

import io.github.aaaasssddf.nightcord.dto.PageCount;
import io.github.aaaasssddf.nightcord.repository.PageViewRepository;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 访问量的读写均为单条语句，MyBatis 代理直接实现仓储接口。 */
@Mapper
public interface PageViewMapper extends PageViewRepository {
    String INSERT_VIEW = "INSERT INTO page_views (site_key, article_id, pv) VALUES (#{siteKey}, #{articleId}, 1) ";
    String ON_CONFLICT = INSERT_VIEW + "ON CONFLICT (site_key, article_id) DO UPDATE SET pv = page_views.pv + 1";

    // 首次插入和并发递增由数据库原子完成。省去默认语句，未知数据库在解析映射时即报错。
    @Override
    @Insert(databaseId = "MySQL", value = INSERT_VIEW + "ON DUPLICATE KEY UPDATE pv = pv + 1")
    @Insert(databaseId = "PostgreSQL", value = ON_CONFLICT)
    @Insert(databaseId = "SQLite", value = ON_CONFLICT)
    void increment(@Param("siteKey") String siteKey, @Param("articleId") String articleId);

    @Override
    @Select("""
            <script>
            SELECT article_id, pv AS total FROM page_views
            WHERE site_key = #{siteKey} AND article_id IN
            <foreach collection="articleIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    List<PageCount> countByArticle(@Param("siteKey") String siteKey, @Param("articleIds") List<String> articleIds);

    @Override
    @Select("SELECT COALESCE(SUM(pv), 0) FROM page_views WHERE site_key = #{siteKey}")
    long siteTotal(@Param("siteKey") String siteKey);
}
