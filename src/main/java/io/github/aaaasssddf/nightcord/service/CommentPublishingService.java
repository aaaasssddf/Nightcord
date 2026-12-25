package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.dto.CommentCreateRequest;
import io.github.aaaasssddf.nightcord.dto.CommentLineage;
import io.github.aaaasssddf.nightcord.dto.CommentResponse;
import io.github.aaaasssddf.nightcord.dto.CommentView;
import io.github.aaaasssddf.nightcord.entity.CommentEntity;
import io.github.aaaasssddf.nightcord.exception.CommentException;
import io.github.aaaasssddf.nightcord.repository.CommentWriteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
class CommentPublishingService implements CommentPublisher {
    private final ArticleCatalog catalog;
    private final CommentWriteRepository comments;
    private final CommentAuthorResolver authors;
    private final GuestAvatars avatars;
    private final UploadTokenIssuer uploads;

    CommentPublishingService(ArticleCatalog catalog, CommentWriteRepository comments,
                             CommentAuthorResolver authors, GuestAvatars avatars, UploadTokenIssuer uploads) {
        this.catalog = catalog;
        this.comments = comments;
        this.authors = authors;
        this.avatars = avatars;
        this.uploads = uploads;
    }

    @Override
    @Transactional
    public CommentResponse create(String siteKey, String articleId, CommentCreateRequest request) {
        // 令牌签发失败时，评论、数字编号和游客头像随发布事务一起回滚。
        var comment = persist(siteKey, articleId, request, null);
        return CommentResponse.from(comment, List.of(), uploads.issue(comment.getId()));
    }

    @Override
    @Transactional
    public CommentView submit(String siteKey, String articleId, CommentCreateRequest request, String rootId) {
        var comment = persist(siteKey, articleId, request, normalizeOptional(rootId));
        return comments.findView(comment.getId());
    }

    private CommentEntity persist(String siteKey, String articleId, CommentCreateRequest input, String expectedRoot) {
        var draft = authors.resolve(input);
        var request = draft.request();
        byte[] guestAvatar = avatars.prepareGuest(request.guestAvatar());
        String siteId = catalog.ensureSiteId(siteKey);
        String pageId = catalog.ensurePageId(siteId, articleId);
        String parentId = normalizeOptional(request.parentId());
        CommentEntity parent = null;
        if (parentId != null) {
            parent = comments.findByIdAndPageId(parentId, pageId)
                    .orElseThrow(() -> new CommentException("Parent comment does not exist"));
            var lineage = comments.lineage(parentId);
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
        comment.setPageId(pageId);
        comment.setParentId(parentId);
        comment.setRootId(rootId);
        comment.setUserId(draft.userId());
        comment.setAvatarKey(draft.avatarKey());
        comment.setNickname(request.nickname().trim());
        comment.setEmail(normalizeOptional(request.email()));
        comment.setWebsite(normalizeOptional(request.website()));
        comment.setContent(request.content().trim());
        comment.setCreatedAt(now);
        comment.setUpdatedAt(now);
        comment.setVersion(0);
        var saved = comments.save(comment);
        if (guestAvatar != null) {
            // 头像和评论在同一事务内写入，游客身份不按邮箱或昵称关联。
            avatars.saveGuest(saved.getId(), guestAvatar);
            saved.setAvatarKey(saved.getId());
        }
        return saved;
    }

    private String normalizeOptional(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim();
        return normalized.isEmpty() ? null : normalized;
    }
}
