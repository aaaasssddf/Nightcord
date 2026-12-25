package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.repository.PageViewRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
public class PageViewService {
    private final PageViewRepository views;

    public PageViewService(PageViewRepository views) {
        this.views = views;
    }

    /** 只在客户端上报访问时调用。同一事务中读回本次递增后的值。 */
    @Transactional
    public long increment(String siteKey, String articleId) {
        String site = ArticleKeys.site(siteKey);
        String article = ArticleKeys.article(articleId);
        views.increment(site, article);
        return views.countByArticle(site, List.of(article)).getFirst().total();
    }

    public long count(String siteKey, String articleId) {
        var rows = views.countByArticle(ArticleKeys.site(siteKey), List.of(ArticleKeys.article(articleId)));
        return rows.isEmpty() ? 0L : rows.getFirst().total();
    }

    public Map<String, Long> counts(String siteKey, List<String> articleIds) {
        return ArticleKeys.counts(siteKey, articleIds, views::countByArticle);
    }

    public long siteTotal(String siteKey) {
        return views.siteTotal(ArticleKeys.site(siteKey));
    }
}
