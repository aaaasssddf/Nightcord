package io.github.aaaasssddf.nightcord.security;

import io.github.aaaasssddf.nightcord.entity.AuthIdentity;

/** 解析游客在本次评论中填写的展示信息，游客身份未经验证。 */
@FunctionalInterface
public interface GuestAccountProvider extends AuthProvider<GuestAccountProvider.Profile, AuthIdentity.Guest> {
    record Profile(String nickname, String email, String website) {}
}
