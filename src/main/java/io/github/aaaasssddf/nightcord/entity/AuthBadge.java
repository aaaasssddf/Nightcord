package io.github.aaaasssddf.nightcord.entity;

import com.fasterxml.jackson.annotation.JsonValue;

/** 公开的认证标识。序列化时只返回代号，不包含外部用户 ID 或签发方地址。 */
public record AuthBadge(String code, String name) {
    public static final AuthBadge GITHUB = new AuthBadge("github", "GitHub");
    public static final AuthBadge GOOGLE = new AuthBadge("google", "Google");
    public static final AuthBadge QQ = new AuthBadge("qq", "QQ");
    public static final AuthBadge OAUTH2 = new AuthBadge("oauth2", "OAuth 2.0");
    public static final AuthBadge OIDC = new AuthBadge("oidc", "OpenID Connect");
    public static final AuthBadge GUEST = new AuthBadge("guest", "游客");
    public static final AuthBadge UNKNOWN = new AuthBadge("unknown", "未知");

    public AuthBadge {
        if (code == null || !code.matches("[a-z][a-z0-9_-]{0,63}") || name == null || name.isBlank()) {
            throw new IllegalArgumentException("认证标识或名称不合法");
        }
    }

    @JsonValue
    public String code() {
        return code;
    }
}
