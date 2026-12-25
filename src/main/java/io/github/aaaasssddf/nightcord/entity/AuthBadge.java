package io.github.aaaasssddf.nightcord.entity;

import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Locale;

/** 公开展示的认证方式。只返回固定代号，不向页面提供签发方地址或外部用户 ID。 */
public enum AuthBadge {
    GITHUB, GOOGLE, QQ, OAUTH2, OIDC, GUEST, UNKNOWN;

    @JsonValue
    public String code() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static AuthBadge fromIssuer(String issuer) {
        if (issuer == null) return UNKNOWN;
        if ("oauth2:github".equals(issuer)) return GITHUB;
        if ("oauth2:qq".equals(issuer)) return QQ;
        if ("https://accounts.google.com".equals(issuer)) return GOOGLE;
        if (issuer.startsWith("oauth2:")) return OAUTH2;
        if (issuer.startsWith("https://")) return OIDC;
        return UNKNOWN;
    }
}
