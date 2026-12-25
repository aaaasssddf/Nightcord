package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.entity.CommentEntity;
import io.github.aaaasssddf.nightcord.entity.CommentStatus;
import io.github.aaaasssddf.nightcord.exception.CommentException;
import io.github.aaaasssddf.nightcord.repository.ModerationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

@Service
class CommentModerationService implements CommentModeration {
    private final ModerationRepository comments;
    private final CommentVisibility visibility;

    CommentModerationService(ModerationRepository comments, CommentVisibility visibility) {
        this.comments = comments;
        this.visibility = visibility;
    }

    @Override
    public List<CommentEntity> listForModeration(String status, String siteKey, String articleId, int page, int limit) {
        if (page < 1 || limit < 1 || limit > 100) {
            throw new IllegalArgumentException("Invalid pagination");
        }
        String filter = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
        if ("ALL".equals(filter)) {
            filter = null;
        } else {
            try {
                CommentStatus.valueOf(filter);
            } catch (IllegalArgumentException invalid) {
                throw new IllegalArgumentException("Unknown comment status");
            }
        }
        return comments.findForModeration(filter,
                siteKey == null ? null : ArticleKeys.site(siteKey),
                articleId == null ? null : ArticleKeys.article(articleId), (page - 1L) * limit, limit);
    }

    @Override
    @Transactional
    public CommentEntity approve(String id, Long expectedVersion) {
        var comment = requireComment(id);
        if (expectedVersion != null && expectedVersion != comment.getVersion()) {
            throw new CommentException("Comment has changed. Refresh and try again.");
        }
        return moderate(comment, CommentStatus.APPROVED);
    }

    @Override
    @Transactional
    public CommentEntity moderate(String id, CommentStatus target) {
        return moderate(requireComment(id), target);
    }

    private CommentEntity moderate(CommentEntity comment, CommentStatus target) {
        return comment.changeStatus(target, visibility::isVisible) ? updateModeration(comment) : comment;
    }

    @Override
    @Transactional
    public CommentEntity setPinned(String id, boolean pinned) {
        var comment = requireComment(id);
        return comment.changePinned(pinned) ? updateModeration(comment) : comment;
    }

    private CommentEntity requireComment(String id) {
        return comments.findById(id).orElseThrow(() -> new CommentException("Comment does not exist"));
    }

    private CommentEntity updateModeration(CommentEntity comment) {
        comment.setUpdatedAt(Math.max(System.currentTimeMillis(), comment.getUpdatedAt()));
        if (!comments.updateModeration(comment)) {
            throw new CommentException("Comment has changed. Refresh and try again.");
        }
        comment.setVersion(comment.getVersion() + 1);
        return comment;
    }
}
