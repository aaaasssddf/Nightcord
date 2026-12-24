package com.nightcord.repository;

import com.nightcord.dto.CommentLineage;
import com.nightcord.dto.CommentPage;
import com.nightcord.dto.CommentView;
import com.nightcord.dto.CommentWindow;
import com.nightcord.dto.PageCount;
import com.nightcord.entity.CommentEntity;

import java.util.List;
import java.util.Optional;

public interface CommentRepository {
    List<CommentEntity> findApprovedByPageId(String pageId);

    List<CommentEntity> findForModeration(String status, String siteKey, String articleId, long offset, int limit);

    CommentLineage lineage(String id);

    default boolean isVisible(String id) {
        return lineage(id).visible();
    }

    CommentPage findApproved(String pageId, CommentWindow window);

    List<PageCount> countByArticle(String siteKey, List<String> keys);

    Optional<String> resolveNumber(long number);

    CommentView findView(String id);

    Optional<CommentView> findApprovedByNumber(long number);

    Optional<CommentEntity> findByIdAndPageId(String id, String pageId);

    Optional<CommentEntity> findById(String id);

    CommentEntity save(CommentEntity comment);

    boolean updateModeration(CommentEntity comment);
}
