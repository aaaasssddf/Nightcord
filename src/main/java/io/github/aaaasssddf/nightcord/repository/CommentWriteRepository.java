package io.github.aaaasssddf.nightcord.repository;

import io.github.aaaasssddf.nightcord.dto.CommentLineage;
import io.github.aaaasssddf.nightcord.dto.CommentView;
import io.github.aaaasssddf.nightcord.entity.CommentEntity;

import java.util.Optional;

/** 发布和导入评论时校验回复链、写入评论并回读新记录。 */
public interface CommentWriteRepository {
    CommentLineage lineage(String id);

    Optional<CommentEntity> findByIdAndPageId(String id, String pageId);

    CommentEntity save(CommentEntity comment);

    CommentView findView(String id);
}
