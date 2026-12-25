package io.github.aaaasssddf.nightcord.dto;

import io.github.aaaasssddf.nightcord.entity.CommentEntity;
import io.github.aaaasssddf.nightcord.util.AvatarUrls;

import java.util.List;

public record CommentResponse(
        String id,
        Long userId,
        String parentId,
        String rootId,
        String nickname,
        String avatarUrl,
        String content,
        String status,
        long createdAt,
        long updatedAt,
        boolean pinned,
        long version,
        String siteKey,
        String articleId,
        List<AttachmentInfo> attachments,
        String uploadToken
) {
    public static CommentResponse from(CommentEntity comment) {
        return from(comment, List.of(), null);
    }

    public static CommentResponse from(CommentEntity comment, List<AttachmentInfo> files, String token) {
        return new CommentResponse(
                comment.getId(),
                comment.getUserId(),
                comment.getParentId(),
                comment.getRootId(),
                comment.getNickname(),
                AvatarUrls.path(comment.getAvatarKey()),
                comment.getContent(),
                comment.getStatus(),
                comment.getCreatedAt(),
                comment.getUpdatedAt(),
                comment.isPinned(),
                comment.getVersion(),
                comment.getSiteKey(),
                comment.getArticleId(),
                files,
                token
        );
    }
}
