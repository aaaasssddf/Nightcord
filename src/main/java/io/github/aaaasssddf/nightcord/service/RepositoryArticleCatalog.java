package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.entity.PageEntity;
import io.github.aaaasssddf.nightcord.entity.SiteEntity;
import io.github.aaaasssddf.nightcord.repository.PageRepository;
import io.github.aaaasssddf.nightcord.repository.SiteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
class RepositoryArticleCatalog implements ArticleCatalog {
    private final SiteRepository sites;
    private final PageRepository pages;

    RepositoryArticleCatalog(SiteRepository sites, PageRepository pages) {
        this.sites = sites;
        this.pages = pages;
    }

    @Override
    public Optional<String> findSiteId(String siteKey) {
        return sites.findBySiteKey(ArticleKeys.site(siteKey)).map(SiteEntity::getId);
    }

    @Override
    public Optional<String> findPageId(String siteKey, String articleId) {
        String article = ArticleKeys.article(articleId);
        return findSiteId(siteKey)
                .flatMap(siteId -> pages.findBySiteIdAndExternalId(siteId, article))
                .map(PageEntity::getId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public String ensureSiteId(String siteKey) {
        String key = ArticleKeys.site(siteKey);
        return sites.findBySiteKey(key).orElseGet(() -> {
            var site = new SiteEntity();
            site.setId(UUID.randomUUID().toString());
            site.setName(key);
            site.setSiteKey(key);
            site.setCreatedAt(System.currentTimeMillis());
            return sites.save(site);
        }).getId();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public String ensurePageId(String siteId, String articleId) {
        String article = ArticleKeys.article(articleId);
        return pages.findBySiteIdAndExternalId(siteId, article).orElseGet(() -> {
            var page = new PageEntity();
            page.setId(UUID.randomUUID().toString());
            page.setSiteId(siteId);
            page.setExternalId(article);
            page.setTitle("");
            page.setCanonicalUrl("");
            page.setCreatedAt(System.currentTimeMillis());
            page.setUpdatedAt(page.getCreatedAt());
            return pages.save(page);
        }).getId();
    }
}
