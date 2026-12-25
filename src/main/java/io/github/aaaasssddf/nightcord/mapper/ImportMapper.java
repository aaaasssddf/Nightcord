package io.github.aaaasssddf.nightcord.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 导入记录以站点、来源、外部编号为联合主键，使用自定义映射保留完整的查询条件。 */
@Mapper
public interface ImportMapper {
    record ImportedComment(String externalId, String commentId, String article, String rootId,
                           String rootExternalId, String fingerprint) {}

    @Select("""
            <script>
            SELECT i.external_id, i.comment_id, p.external_id AS article,
                   COALESCE(c.root_id, c.id) AS root_id,
                   COALESCE(r.external_id, i.external_id) AS root_external_id, i.fingerprint
            FROM comment_imports i
            JOIN comments c ON c.id = i.comment_id
            JOIN pages p ON c.page_id = p.id AND p.site_id = i.site_id
            LEFT JOIN comment_imports r ON r.comment_id = c.root_id
            WHERE i.site_id = #{site} AND i.source = #{source} AND i.external_id IN
            <foreach collection="keys" item="key" open="(" separator="," close=")">#{key}</foreach>
            </script>
            """)
    List<ImportedComment> lookup(@Param("site") String site, @Param("source") String source,
                                 @Param("keys") List<String> keys);

    @Insert("""
            INSERT INTO comment_imports(site_id, source, external_id, comment_id, fingerprint)
            VALUES (#{site}, #{source}, #{key}, #{id}, #{fingerprint})
            """)
    void insert(@Param("site") String site, @Param("source") String source, @Param("key") String key,
                @Param("id") String id, @Param("fingerprint") String fingerprint);
}
