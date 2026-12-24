package com.nightcord.repository.sql;

import com.nightcord.repository.ImportRepository;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Repository
class JdbcImportRepository implements ImportRepository {
    private final NamedParameterJdbcTemplate jdbc;

    JdbcImportRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<String, Existing> lookup(String site, String source, List<String> keys) {
        var result = new HashMap<String, Existing>();
        for (int offset = 0; offset < keys.size(); offset += 400) {
            var chunk = keys.subList(offset, Math.min(keys.size(), offset + 400));
            jdbc.query("""
                    SELECT i.external_id, i.comment_id, i.fingerprint, p.external_id AS article,
                           COALESCE(c.root_id, c.id) AS root_uuid,
                           COALESCE(r.external_id, i.external_id) AS root_external_id
                    FROM comment_imports i
                    JOIN comments c ON c.id = i.comment_id
                    JOIN pages p ON c.page_id = p.id AND p.site_id = i.site_id
                    LEFT JOIN comment_imports r ON r.comment_id = c.root_id
                    WHERE i.site_id = :site AND i.source = :source AND i.external_id IN (:keys)
                    """, Map.of("site", site, "source", source, "keys", chunk), rs -> {
                result.put(rs.getString("external_id"), new Existing(rs.getString("comment_id"),
                        rs.getString("article"), rs.getString("root_uuid"), rs.getString("root_external_id"),
                        rs.getString("fingerprint")));
            });
        }
        return result;
    }

    @Override
    public void save(String site, String source, String key, String id, String fingerprint) {
        jdbc.getJdbcOperations().update("""
                INSERT INTO comment_imports(site_id, source, external_id, comment_id, fingerprint)
                VALUES (?, ?, ?, ?, ?)
                """, site, source, key, id, fingerprint);
    }
}
