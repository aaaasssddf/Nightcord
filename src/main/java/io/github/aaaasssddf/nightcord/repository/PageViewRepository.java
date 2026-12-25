package io.github.aaaasssddf.nightcord.repository;

import io.github.aaaasssddf.nightcord.dto.PageCount;

import java.util.List;

public interface PageViewRepository {
    void increment(String siteKey, String articleId);

    List<PageCount> countByArticle(String siteKey, List<String> articleIds);

    long siteTotal(String siteKey);
}
