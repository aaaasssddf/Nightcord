package com.nightcord.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nightcord.dto.CommentImportBatch;
import com.nightcord.dto.CommentImportBatch.Entry;
import com.nightcord.dto.CommentLineage;
import com.nightcord.entity.CommentEntity;
import com.nightcord.entity.PageEntity;
import com.nightcord.entity.SiteEntity;
import com.nightcord.repository.CommentRepository;
import com.nightcord.repository.ImportRepository;
import com.nightcord.repository.PageRepository;
import com.nightcord.repository.SiteRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

@Service
public class CommentImportService {
    public record Result(boolean dryRun, int total, int imported, int wouldImport, int skipped, Map<String, String> ids) {}

    private record Reference(String id, String article, String root, String rootExternalId, int depth) {}
    private record Planned(Entry entry, CommentEntity comment, String fingerprint) {}

    private final SiteRepository sites;
    private final PageRepository pages;
    private final CommentRepository comments;
    private final ImportRepository imports;
    private final ObjectMapper json;

    public CommentImportService(SiteRepository sites, PageRepository pages, CommentRepository comments,
                                ImportRepository imports, ObjectMapper json) {
        this.sites = sites;
        this.pages = pages;
        this.comments = comments;
        this.imports = imports;
        this.json = json;
    }

    @Transactional
    public Result execute(CommentImportBatch batch) {
        var site = sites.findBySiteKey(batch.siteKey());
        var keys = new LinkedHashSet<>(batch.entries().keySet());
        for (Entry item : batch.entries().values()) {
            if (item.parentId() != null) keys.add(item.parentId());
        }
        var existing = site.map(s -> imports.lookup(s.getId(), batch.source(), List.copyOf(keys))).orElse(Map.of());
        var ids = new LinkedHashMap<String, String>();
        var plan = plan(batch, existing, ids);
        if (!batch.dryRun() && !plan.isEmpty()) {
            String siteId = site.orElseGet(() -> createSite(batch.siteKey())).getId();
            var pageIds = new HashMap<String, String>();
            for (var item : plan) {
                var comment = item.comment();
                comment.setPageId(pageIds.computeIfAbsent(item.entry().articleId(), key -> pageId(siteId, key)));
                comments.save(comment);
                imports.save(siteId, batch.source(), item.entry().externalId(), comment.getId(), item.fingerprint());
            }
        }
        int total = batch.entries().size();
        return new Result(batch.dryRun(), total, batch.dryRun() ? 0 : plan.size(),
                plan.size(), total - plan.size(), batch.dryRun() ? Map.of() : ids);
    }

    private List<Planned> plan(CommentImportBatch batch, Map<String, ImportRepository.Existing> existing, Map<String, String> ids) {
        var references = new HashMap<String, Reference>();
        var ready = new ArrayDeque<Entry>();
        var waiting = new HashMap<String, List<Entry>>();
        for (Entry entry : batch.entries().values()) {
            var prior = existing.get(entry.externalId());
            if (prior != null) {
                if (!prior.fingerprint().equals(fingerprint(entry))) {
                    throw new DuplicateKeyException("Existing source id has different content");
                }
                ids.put(entry.externalId(), prior.id());
            } else if (entry.parentId() == null) {
                ready.add(entry);
            } else if (existing.containsKey(entry.parentId())) {
                references.computeIfAbsent(entry.parentId(), key -> {
                    var p = existing.get(key);
                    return new Reference(p.id(), p.article(), p.root(), p.rootExternalId(), comments.lineage(p.id()).depth());
                });
                ready.add(entry);
            } else if (batch.entries().containsKey(entry.parentId())) {
                waiting.computeIfAbsent(entry.parentId(), key -> new ArrayList<>()).add(entry);
            } else {
                throw new IllegalArgumentException("Missing parent for external id " + entry.externalId());
            }
        }
        var plan = new ArrayList<Planned>();
        while (!ready.isEmpty()) {
            Entry entry = ready.remove();
            Reference parent = references.get(entry.parentId());
            if (parent != null) {
                if (!parent.article().equals(entry.articleId())) throw new IllegalArgumentException("Cross-article reply");
                if (entry.rootId() != null && !entry.rootId().equals(parent.rootExternalId())) {
                    throw new IllegalArgumentException("Incorrect thread root for external id " + entry.externalId());
                }
                if (parent.depth() < 1 || parent.depth() >= CommentLineage.MAX_DEPTH) {
                    throw new IllegalArgumentException("Invalid comment thread depth");
                }
            }
            CommentEntity comment = createComment(entry, parent);
            String id = comment.getId();
            ids.put(entry.externalId(), id);
            references.put(entry.externalId(), parent == null
                    ? new Reference(id, entry.articleId(), id, entry.externalId(), 1)
                    : new Reference(id, entry.articleId(), parent.root(), parent.rootExternalId(), parent.depth() + 1));
            plan.add(new Planned(entry, comment, fingerprint(entry)));
            ready.addAll(waiting.getOrDefault(entry.externalId(), List.of()));
        }
        if (ids.size() != batch.entries().size()) throw new IllegalArgumentException("Circular comment references");
        return plan;
    }

    private String fingerprint(Entry entry) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(entry));
            return HexFormat.of().formatHex(hash);
        } catch (JsonProcessingException | NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Cannot fingerprint imported comment", exception);
        }
    }

    private SiteEntity createSite(String key) {
        var site = new SiteEntity();
        site.setId(UUID.randomUUID().toString());
        site.setName(key);
        site.setSiteKey(key);
        site.setCreatedAt(System.currentTimeMillis());
        return sites.save(site);
    }

    private String pageId(String siteId, String article) {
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

    private CommentEntity createComment(Entry entry, Reference parent) {
        var comment = new CommentEntity();
        comment.setId(UUID.randomUUID().toString());
        if (parent != null) {
            comment.setParentId(parent.id());
            comment.setRootId(parent.root());
        }
        comment.setNickname(entry.nickname());
        comment.setEmail(entry.email());
        comment.setWebsite(entry.website());
        comment.setContent(entry.content());
        comment.setStatus(entry.status().name());
        comment.setCreatedAt(entry.createdAt() == null ? System.currentTimeMillis() : entry.createdAt());
        comment.setUpdatedAt(entry.updatedAt() == null ? comment.getCreatedAt() : entry.updatedAt());
        return comment;
    }
}
