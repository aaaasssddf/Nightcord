package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.entity.CommentEntity;
import io.github.aaaasssddf.nightcord.entity.CommentStatus;

import java.util.List;

/** 管理员审核队列与审核操作。 */
public interface CommentModeration {
    List<CommentEntity> listForModeration(String status, String siteKey, String articleId, int page, int limit);

    CommentEntity approve(String id, Long expectedVersion);

    CommentEntity moderate(String id, CommentStatus target);

    CommentEntity setPinned(String id, boolean pinned);
}
