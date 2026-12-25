package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.dto.PageCount;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

/** 评论和浏览量共用站点及文章标识，保留路径大小写和末尾斜杠。 */
final class ArticleKeys {
    private ArticleKeys() {}

    static String site(String value) {
        return required(value, 100, "siteKey");
    }

    static String article(String value) {
        return required(value, 200, "articleId");
    }

    private static String required(String value, int maxLength, String field) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    /** 一次查询去重后的文章，未命中的计数保留为零。 */
    static Map<String, Long> counts(String siteKey, List<String> articleIds,
                                    BiFunction<String, List<String>, List<PageCount>> query) {
        String site = site(siteKey);
        if (articleIds == null || articleIds.isEmpty() || articleIds.size() > 100) {
            throw new IllegalArgumentException("Expected 1 to 100 articles");
        }
        var result = new LinkedHashMap<String, Long>();
        articleIds.forEach(key -> result.put(article(key), 0L));
        for (PageCount count : query.apply(site, List.copyOf(result.keySet()))) {
            result.put(count.articleId(), count.total());
        }
        return result;
    }
}
