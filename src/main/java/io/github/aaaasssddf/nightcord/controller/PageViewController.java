package io.github.aaaasssddf.nightcord.controller;

import io.github.aaaasssddf.nightcord.service.PageViewService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/sites/{siteKey}/views")
public class PageViewController {
    private final PageViewService views;

    public PageViewController(PageViewService views) {
        this.views = views;
    }

    @GetMapping
    public Map<String, Long> read(@PathVariable String siteKey, @RequestParam(required = false) String articleId) {
        return Map.of("pv", articleId == null ? views.siteTotal(siteKey) : views.count(siteKey, articleId));
    }

    @PostMapping
    public Map<String, Long> recordVisit(@PathVariable String siteKey, @RequestParam String articleId) {
        return Map.of("pv", views.increment(siteKey, articleId));
    }
}
