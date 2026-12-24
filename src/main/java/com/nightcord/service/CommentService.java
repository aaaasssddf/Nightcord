package com.nightcord.service;

import com.nightcord.dto.CommentCreateRequest;
import com.nightcord.dto.CommentLineage;
import com.nightcord.dto.CommentPage;
import com.nightcord.dto.CommentView;
import com.nightcord.dto.CommentWindow;
import com.nightcord.dto.PageCount;
import com.nightcord.entity.Account;
import com.nightcord.entity.CommentEntity;
import com.nightcord.entity.CommentStatus;
import com.nightcord.entity.PageEntity;
import com.nightcord.entity.SiteEntity;
import com.nightcord.exception.CommentException;
import com.nightcord.repository.CommentRepository;
import com.nightcord.repository.PageRepository;
import com.nightcord.repository.SiteRepository;
import com.nightcord.security.CurrentAccount;
import com.nightcord.security.GuestAccountProvider;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class CommentService {
    private final SiteRepository siteRepository;
    private final PageRepository pageRepository;
    private final CommentRepository commentRepository;
    private final CurrentAccount currentAccount;
    private final GuestAccountProvider guests;
    private final Validator validator;

    public CommentService(
            SiteRepository siteRepository,
            PageRepository pageRepository,
            CommentRepository commentRepository,
            CurrentAccount currentAccount,
            GuestAccountProvider guests,
            Validator validator
    ) {
        this.siteRepository = siteRepository;
        this.pageRepository = pageRepository;
        this.commentRepository = commentRepository;
        this.currentAccount = currentAccount;
        this.guests = guests;
        this.validator = validator;
    }

    @Transactional(readOnly = true)
    public List<CommentEntity> listApproved(String siteKey, String articleId) {
        Optional<PageEntity> page = findPage(siteKey, articleId);
        return page.map(pageEntity -> commentRepository.findApprovedByPageId(pageEntity.getId()))
                .orElseGet(List::of);
    }

    public List<CommentEntity> listPending(int page, int limit) {
        return listForModeration("PENDING", null, null, page, limit);
    }

    public List<CommentEntity> listForModeration(String status, String siteKey, String articleId, int page, int limit) {
        if (page < 1 || limit < 1 || limit > 100) {
            throw new IllegalArgumentException("Invalid pagination");
        }
        String filter = normalizeRequired(status, 16, "status").toUpperCase(Locale.ROOT);
        if ("ALL".equals(filter)) {
            filter = null;
        } else {
            try {
                CommentStatus.valueOf(filter);
            } catch (IllegalArgumentException invalid) {
                throw new IllegalArgumentException("Unknown comment status");
            }
        }
        return commentRepository.findForModeration(filter,
                siteKey == null ? null : normalizeRequired(siteKey, 100, "siteKey"),
                articleId == null ? null : normalizeRequired(articleId, 200, "articleId"), (page - 1L) * limit, limit);
    }

    public boolean isVisible(String id) {
        return commentRepository.isVisible(id);
    }

    @Transactional(readOnly = true)
    public CommentPage listApproved(String siteKey, String articleId, CommentWindow window) {
        return findPage(siteKey, articleId)
                .map(page -> commentRepository.findApproved(page.getId(), window))
                .orElse(CommentPage.EMPTY);
    }

    public Map<String, Long> counts(String siteKey, List<String> articleIds) {
        String site = normalizeRequired(siteKey, 100, "siteKey");
        if (articleIds == null || articleIds.isEmpty() || articleIds.size() > 100) {
            throw new IllegalArgumentException("Expected 1 to 100 articles");
        }
        var result = new LinkedHashMap<String, Long>();
        articleIds.forEach(key -> result.put(normalizeRequired(key, 200, "articleId"), 0L));
        for (PageCount count : commentRepository.countByArticle(site, List.copyOf(result.keySet()))) {
            result.put(count.articleId(), count.total());
        }
        return result;
    }

    public Optional<CommentView> findApproved(long number) {
        return commentRepository.findApprovedByNumber(number);
    }

    public String resolveParent(long number) {
        return number == 0 ? null : commentRepository.resolveNumber(number)
                .orElseThrow(() -> new CommentException("Parent comment does not exist"));
    }

    @Transactional
    public CommentView submit(String siteKey, String articleId, CommentCreateRequest request, String rootId) {
        var comment = persist(siteKey, articleId, request, normalizeOptional(rootId));
        return commentRepository.findView(comment.getId());
    }

    @Transactional
    public CommentEntity create(String siteKey, String articleId, CommentCreateRequest request) {
        return persist(siteKey, articleId, request, null);
    }

    private CommentEntity persist(String siteKey, String articleId, CommentCreateRequest input, String expectedRoot) {
        // 先确定当前用户身份再校验评论，允许已登录的客户端省略游客字段或保留旧值。
        var account = currentAccount.current();
        var request = account.map(user -> new CommentCreateRequest(user.nickname(), user.email(), user.website(),
                input.content(), input.parentId())).orElseGet(() -> {
            var guest = guests.authenticate(new GuestAccountProvider.Profile(
                    input.nickname(), input.email(), input.website()));
            return new CommentCreateRequest(guest.nickname(), guest.email(), guest.website(),
                    input.content(), input.parentId());
        });
        var violations = validator.validate(request);
        if (!violations.isEmpty()) throw new ConstraintViolationException(violations);

        PageEntity page = findOrCreatePage(siteKey, articleId);
        String parentId = normalizeOptional(request.parentId());
        CommentEntity parent = null;
        if (parentId != null) {
            parent = commentRepository.findByIdAndPageId(parentId, page.getId())
                    .orElseThrow(() -> new CommentException("Parent comment does not exist"));
            var lineage = commentRepository.lineage(parentId);
            if (!lineage.visible()) {
                throw new CommentException("Parent comment does not exist");
            }
            if (lineage.depth() >= CommentLineage.MAX_DEPTH) {
                throw new CommentException("Maximum reply depth reached");
            }
        }

        String rootId = parent == null ? null : Optional.ofNullable(parent.getRootId()).orElse(parent.getId());
        if (expectedRoot != null && !expectedRoot.equals(rootId)) {
            throw new CommentException("Invalid reply thread");
        }
        long now = System.currentTimeMillis();
        CommentEntity comment = new CommentEntity();
        comment.setId(UUID.randomUUID().toString());
        comment.setPageId(page.getId());
        comment.setParentId(parentId);
        comment.setRootId(rootId);
        comment.setUserId(account.map(Account::id).orElse(null));
        comment.setNickname(request.nickname().trim());
        comment.setEmail(normalizeOptional(request.email()));
        comment.setWebsite(normalizeOptional(request.website()));
        comment.setContent(request.content().trim());
        comment.setStatus(CommentStatus.PENDING.name());
        comment.setCreatedAt(now);
        comment.setUpdatedAt(now);
        comment.setVersion(0);
        return commentRepository.save(comment);
    }

    @Transactional
    public CommentEntity approve(String id) {
        return approve(id, null);
    }

    @Transactional
    public CommentEntity approve(String id, Long expectedVersion) {
        var comment = requireComment(id);
        if (expectedVersion != null && expectedVersion != comment.getVersion()) {
            throw new CommentException("Comment has changed. Refresh and try again.");
        }
        return moderate(comment, CommentStatus.APPROVED);
    }

    @Transactional
    public CommentEntity moderate(String id, CommentStatus target) {
        return moderate(requireComment(id), target);
    }

    private CommentEntity moderate(CommentEntity comment, CommentStatus target) {
        var previous = CommentStatus.valueOf(comment.getStatus());
        if (previous == target) {
            return comment;
        }
        if (previous == CommentStatus.DELETED && target != CommentStatus.PENDING) {
            throw new CommentException("Restore the deleted comment first");
        }
        if (target == CommentStatus.PENDING && previous == CommentStatus.APPROVED) {
            throw new CommentException("Approved comments cannot be restored");
        }
        if (target == CommentStatus.APPROVED && comment.getParentId() != null && !isVisible(comment.getParentId())) {
            throw new CommentException("Approve the parent thread first");
        }
        comment.setStatus(target.name());
        comment.setPinned(false);
        return updateModeration(comment);
    }

    @Transactional
    public CommentEntity setPinned(String id, boolean pinned) {
        var comment = requireComment(id);
        if (pinned && (comment.getParentId() != null || !CommentStatus.APPROVED.name().equals(comment.getStatus()))) {
            throw new CommentException("Only approved root comments can be pinned");
        }
        if (comment.isPinned() == pinned) {
            return comment;
        }
        comment.setPinned(pinned);
        return updateModeration(comment);
    }

    private CommentEntity requireComment(String id) {
        return commentRepository.findById(id).orElseThrow(() -> new CommentException("Comment does not exist"));
    }

    private CommentEntity updateModeration(CommentEntity comment) {
        comment.setUpdatedAt(Math.max(System.currentTimeMillis(), comment.getUpdatedAt()));
        if (!commentRepository.updateModeration(comment)) {
            throw new CommentException("Comment has changed. Refresh and try again.");
        }
        comment.setVersion(comment.getVersion() + 1);
        return comment;
    }

    private PageEntity findOrCreatePage(String siteKey, String articleId) {
        String normalizedSiteKey = normalizeRequired(siteKey, 100, "siteKey");
        String normalizedArticleId = normalizeRequired(articleId, 200, "articleId");
        SiteEntity site = siteRepository.findBySiteKey(normalizedSiteKey).orElseGet(() -> {
            SiteEntity created = new SiteEntity();
            created.setId(UUID.randomUUID().toString());
            created.setSiteKey(normalizedSiteKey);
            created.setName(normalizedSiteKey);
            created.setCreatedAt(System.currentTimeMillis());
            return siteRepository.save(created);
        });
        return pageRepository.findBySiteIdAndExternalId(site.getId(), normalizedArticleId).orElseGet(() -> {
            long now = System.currentTimeMillis();
            PageEntity created = new PageEntity();
            created.setId(UUID.randomUUID().toString());
            created.setSiteId(site.getId());
            created.setExternalId(normalizedArticleId);
            created.setTitle("");
            created.setCanonicalUrl("");
            created.setCreatedAt(now);
            created.setUpdatedAt(now);
            return pageRepository.save(created);
        });
    }

    private Optional<PageEntity> findPage(String siteKey, String articleId) {
        String normalizedSiteKey = normalizeRequired(siteKey, 100, "siteKey");
        String normalizedArticleId = normalizeRequired(articleId, 200, "articleId");
        return siteRepository.findBySiteKey(normalizedSiteKey)
                .flatMap(site -> pageRepository.findBySiteIdAndExternalId(site.getId(), normalizedArticleId));
    }

    private String normalizeRequired(String value, int maxLength, String field) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private String normalizeOptional(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim();
        return normalized.isEmpty() ? null : normalized;
    }
}
