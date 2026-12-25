package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.dto.CommentPage;
import io.github.aaaasssddf.nightcord.dto.CommentView;
import io.github.aaaasssddf.nightcord.dto.CommentWindow;
import io.github.aaaasssddf.nightcord.entity.CommentEntity;
import io.github.aaaasssddf.nightcord.exception.CommentException;
import io.github.aaaasssddf.nightcord.repository.CommentReadRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@Transactional(readOnly = true)
class CommentQueryService implements CommentQueries, CommentVisibility {
    private final ArticleLookup catalog;
    private final CommentReadRepository comments;

    CommentQueryService(ArticleLookup catalog, CommentReadRepository comments) {
        this.catalog = catalog;
        this.comments = comments;
    }

    @Override
    public List<CommentEntity> listApproved(String siteKey, String articleId) {
        return catalog.findPageId(siteKey, articleId)
                .map(comments::findApprovedByPageId)
                .orElseGet(List::of);
    }

    @Override
    public CommentPage listApproved(String siteKey, String articleId, CommentWindow window) {
        return catalog.findPageId(siteKey, articleId)
                .map(pageId -> comments.findApproved(pageId, window))
                .orElse(CommentPage.EMPTY);
    }

    @Override
    public Map<String, Long> counts(String siteKey, List<String> articleIds) {
        return ArticleKeys.counts(siteKey, articleIds, comments::countByArticle);
    }

    @Override
    public Optional<CommentView> findApproved(long number) {
        return comments.findApprovedByNumber(number);
    }

    @Override
    public String resolveParent(long number) {
        return number == 0 ? null : comments.resolveNumber(number)
                .orElseThrow(() -> new CommentException("Parent comment does not exist"));
    }

    @Override
    public boolean isVisible(String commentId) {
        return comments.isVisible(commentId);
    }
}
