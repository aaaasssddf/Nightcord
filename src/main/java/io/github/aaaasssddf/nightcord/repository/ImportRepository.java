package io.github.aaaasssddf.nightcord.repository;

import java.util.List;
import java.util.Map;

public interface ImportRepository {
    record Existing(String id, String article, String root, String rootExternalId, String fingerprint) {}

    Map<String, Existing> lookup(String site, String source, List<String> keys);

    void save(String site, String source, String key, String id, String fingerprint);
}
