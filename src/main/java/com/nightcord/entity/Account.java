package com.nightcord.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.security.Principal;

/** 仅供用户本人和管理员查看，不能随公开评论返回。 */
public record Account(long id, String email, String nickname, String website, String role,
                      boolean enabled, long createdAt) implements Principal {
    @Override
    @JsonIgnore
    public String getName() {
        return Long.toString(id);
    }
}
