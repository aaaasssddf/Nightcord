package io.github.aaaasssddf.nightcord.repository;

/** 组合评论仓储的三个职责，公开查询和发布共用同一套回复链可见性规则。 */
public interface CommentRepository extends CommentReadRepository, CommentWriteRepository, ModerationRepository {
    @Override
    default boolean isVisible(String id) {
        return lineage(id).visible();
    }
}
