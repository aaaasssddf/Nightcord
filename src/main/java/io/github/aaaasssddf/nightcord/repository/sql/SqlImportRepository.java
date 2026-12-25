package io.github.aaaasssddf.nightcord.repository.sql;

import io.github.aaaasssddf.nightcord.mapper.ImportMapper;
import io.github.aaaasssddf.nightcord.repository.ImportRepository;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Repository
class SqlImportRepository implements ImportRepository {
    private static final int BATCH_SIZE = 400;
    private final ImportMapper mapper;

    SqlImportRepository(ImportMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Map<String, Existing> lookup(String site, String source, List<String> keys) {
        var result = new HashMap<String, Existing>();
        // 一批可能同时包含待导入编号和父评论编号，分段查询以限制 SQL 参数数量。
        for (int offset = 0; offset < keys.size(); offset += BATCH_SIZE) {
            var chunk = keys.subList(offset, Math.min(keys.size(), offset + BATCH_SIZE));
            for (var row : mapper.lookup(site, source, chunk)) {
                result.put(row.externalId(), new Existing(row.commentId(), row.article(), row.rootId(),
                        row.rootExternalId(), row.fingerprint()));
            }
        }
        return result;
    }

    @Override
    public void save(String site, String source, String key, String id, String fingerprint) {
        mapper.insert(site, source, key, id, fingerprint);
    }
}
