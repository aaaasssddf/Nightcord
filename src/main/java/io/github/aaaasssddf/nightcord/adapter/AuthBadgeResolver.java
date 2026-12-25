package io.github.aaaasssddf.nightcord.adapter;

import io.github.aaaasssddf.nightcord.entity.AuthBadge;

/** 还原历史用户的公开标识，无需依赖当前启用的登录渠道或前端协议。 */
@FunctionalInterface
public interface AuthBadgeResolver {
    AuthBadge badgeForIssuer(String issuer);
}
