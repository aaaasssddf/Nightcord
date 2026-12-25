package io.github.aaaasssddf.nightcord.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.github.aaaasssddf.nightcord.util.AvatarUrls;

import java.security.Principal;

/** 仅供用户本人和管理员查看，不能随公开评论返回。 */
public record Account(long id, String email, String nickname, String website, String role,
                      boolean enabled, long createdAt, AuthBadge authProvider,
                      @JsonIgnore String avatarKey) implements Principal {
    @JsonProperty("avatarUrl")
    public String avatarUrl() {
        return avatarKey == null ? null : AvatarUrls.path(avatarKey);
    }

    @Override
    @JsonIgnore
    public String getName() {
        return Long.toString(id);
    }
}
