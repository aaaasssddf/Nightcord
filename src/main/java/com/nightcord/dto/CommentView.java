package com.nightcord.dto;

public record CommentView(
        String id, String parentId, String rootId, String nickname, String website,
        String content, long createdAt, String status, long publicId, Long parentNumber, String parentName,
        String siteKey, String articleId, boolean pinned, Long userId
) {
    public boolean pending() {
        return "PENDING".equals(status);
    }
}
