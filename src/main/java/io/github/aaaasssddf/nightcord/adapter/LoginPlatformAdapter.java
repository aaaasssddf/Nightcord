package io.github.aaaasssddf.nightcord.adapter;

import io.github.aaaasssddf.nightcord.entity.AuthBadge;

import java.net.URI;
import java.util.List;

/** 平台的展示与头像策略。即使暂时停用此渠道，历史评论仍能识别同一个签发方。 */
public interface LoginPlatformAdapter {
    AuthBadge badge();

    default String registrationId() {
        return badge().code();
    }

    /** OIDC 平台需要覆盖此方法，返回与 ID Token 中 iss 完全一致的地址。 */
    default String issuer() {
        return "oauth2:" + registrationId();
    }

    default String loginIcon() {
        return badge().code() + ".svg";
    }

    default String actionLabel() {
        return badge().name();
    }

    default List<String> avatarFields() {
        return List.of();
    }

    /** 仅返回本平台可信主机和路径对应的 HTTPS 地址。无法确认时返回 null。 */
    default URI trustedAvatar(URI candidate) {
        return null;
    }
}
