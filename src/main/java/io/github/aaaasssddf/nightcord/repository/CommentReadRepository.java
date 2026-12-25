package io.github.aaaasssddf.nightcord.repository;

import io.github.aaaasssddf.nightcord.dto.CommentPage;
import io.github.aaaasssddf.nightcord.dto.CommentView;
import io.github.aaaasssddf.nightcord.dto.CommentWindow;
import io.github.aaaasssddf.nightcord.dto.PageCount;
import io.github.aaaasssddf.nightcord.entity.CommentEntity;

import java.util.List;
import java.util.Optional;

/** 公开评论查询与编号解析，不提供修改评论或读取审核队列的能力。 */
public interface CommentReadRepository {
    List<CommentEntity> findApprovedByPageId(String pageId);

    CommentPage findApproved(String pageId, CommentWindow window);

    List<PageCount> countByArticle(String siteKey, List<String> keys);

    Optional<String> resolveNumber(long number);

    Optional<CommentView> findApprovedByNumber(long number);

    boolean isVisible(String id);
}
