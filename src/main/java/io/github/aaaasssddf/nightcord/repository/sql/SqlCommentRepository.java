package io.github.aaaasssddf.nightcord.repository.sql;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import io.github.aaaasssddf.nightcord.dto.CommentLineage;
import io.github.aaaasssddf.nightcord.dto.CommentPage;
import io.github.aaaasssddf.nightcord.dto.CommentView;
import io.github.aaaasssddf.nightcord.dto.CommentWindow;
import io.github.aaaasssddf.nightcord.dto.PageCount;
import io.github.aaaasssddf.nightcord.entity.CommentEntity;
import io.github.aaaasssddf.nightcord.mapper.CommentMapper;
import io.github.aaaasssddf.nightcord.repository.CommentRepository;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
public class SqlCommentRepository implements CommentRepository {
    private final CommentMapper mapper;

    public SqlCommentRepository(CommentMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<CommentEntity> findApprovedByPageId(String pageId) {
        return mapper.findVisible(pageId);
    }

    @Override
    public List<CommentEntity> findForModeration(String status, String siteKey, String articleId, long offset, int limit) {
        return mapper.findForModeration(status, siteKey, articleId, offset, limit);
    }

    @Override
    public CommentLineage lineage(String id) {
        return mapper.lineage(id);
    }

    @Override
    public CommentPage findApproved(String pageId, CommentWindow window) {
        var totals = mapper.countVisible(pageId);
        if (totals.count() == 0) {
            return CommentPage.EMPTY;
        }
        var rows = window.cursor() ? mapper.findCursorWindow(pageId, window, window.limit() + 1)
                : mapper.findWindow(pageId, window, window.limit() + 1);
        int end = Math.min(window.limit(), rows.size());
        if (window.cursor()) {
            // Twikoo 用最早一条未置顶评论的时间作为下一页游标，时间戳相同的评论必须放在同一页。
            int pinned = 0;
            while (pinned < rows.size() && rows.get(pinned).pinned()) pinned++;
            end = Math.min(pinned + window.limit(), rows.size());
            while (end < rows.size() && rows.get(end).createdAt() == rows.get(end - 1).createdAt()) end++;
        }
        boolean more = rows.size() > end;
        var items = new ArrayList<>(rows.subList(0, end));
        if (!window.flat() && !items.isEmpty()) {
            var rootIds = items.stream().map(CommentView::id).toList();
            for (int i = 0; i < rootIds.size(); i += 500) {
                items.addAll(mapper.findReplies(pageId, rootIds.subList(i, Math.min(i + 500, rootIds.size()))));
            }
        }
        return new CommentPage(items, totals.count(), totals.roots(), more);
    }

    @Override
    public List<PageCount> countByArticle(String siteKey, List<String> keys) {
        return mapper.countByArticle(siteKey, keys);
    }

    @Override
    public Optional<String> resolveNumber(long number) {
        return Optional.ofNullable(mapper.resolveNumber(number));
    }

    @Override
    public CommentView findView(String id) {
        return mapper.findView(id);
    }

    @Override
    public Optional<CommentView> findApprovedByNumber(long number) {
        return Optional.ofNullable(mapper.findApprovedByNumber(number));
    }

    @Override
    public Optional<CommentEntity> findByIdAndPageId(String id, String pageId) {
        return Optional.ofNullable(mapper.selectOne(
                Wrappers.lambdaQuery(CommentEntity.class)
                        .eq(CommentEntity::getId, id)
                        .eq(CommentEntity::getPageId, pageId)
        ));
    }

    @Override
    public Optional<CommentEntity> findById(String id) {
        return Optional.ofNullable(mapper.findWithAvatar(id));
    }

    @Override
    public CommentEntity save(CommentEntity comment) {
        mapper.insert(comment);
        mapper.allocateNumber(comment.getId());
        return comment;
    }

    @Override
    public boolean updateModeration(CommentEntity comment) {
        return mapper.updateModeration(comment) == 1;
    }
}
