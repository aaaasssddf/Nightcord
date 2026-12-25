package io.github.aaaasssddf.nightcord.repository;

import io.github.aaaasssddf.nightcord.entity.CommentEntity;

import java.util.List;
import java.util.Optional;

/** 审核队列和带版本校验的审核操作。 */
public interface ModerationRepository {
    List<CommentEntity> findForModeration(String status, String siteKey, String articleId, long offset, int limit);

    Optional<CommentEntity> findById(String id);

    boolean updateModeration(CommentEntity comment);
}
