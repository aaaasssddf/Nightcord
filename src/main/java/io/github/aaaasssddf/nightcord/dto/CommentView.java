package io.github.aaaasssddf.nightcord.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.github.aaaasssddf.nightcord.entity.AuthBadge;

public record CommentView(
        String id, String parentId, String rootId, String nickname, String website,
        String content, long createdAt, String status, long publicId, Long parentNumber, String parentName,
        String siteKey, String articleId, boolean pinned, Long userId,
        @JsonIgnore String issuer, @JsonIgnore boolean imported, @JsonIgnore String avatarKey
) {
    public AuthBadge authProvider() {
        if (imported) return AuthBadge.UNKNOWN;
        return userId == null ? AuthBadge.GUEST : AuthBadge.fromIssuer(issuer);
    }

    public boolean pending() {
        return "PENDING".equals(status);
    }
}
