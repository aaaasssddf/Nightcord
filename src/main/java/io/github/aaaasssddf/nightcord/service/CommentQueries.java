package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.dto.CommentPage;
import io.github.aaaasssddf.nightcord.dto.CommentView;
import io.github.aaaasssddf.nightcord.dto.CommentWindow;
import io.github.aaaasssddf.nightcord.entity.CommentEntity;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 公开评论的读取接口。审核队列与状态变更由 CommentModeration 提供。 */
public interface CommentQueries {
    List<CommentEntity> listApproved(String siteKey, String articleId);

    CommentPage listApproved(String siteKey, String articleId, CommentWindow window);

    Map<String, Long> counts(String siteKey, List<String> articleIds);

    Optional<CommentView> findApproved(long number);

    String resolveParent(long number);
}
