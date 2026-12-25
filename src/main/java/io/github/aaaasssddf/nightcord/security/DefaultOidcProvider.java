package io.github.aaaasssddf.nightcord.security;

import io.github.aaaasssddf.nightcord.entity.AuthIdentity;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.time.Instant;

@Component
public class DefaultOidcProvider implements OidcProvider {
    @Override
    public AuthIdentity.External authenticate(OAuth2AuthenticationToken token) {
        if (!supports(token) || !token.isAuthenticated()) throw AuthIdentity.invalidExternal();

        // 直接读取 Spring 已验证的 ID Token 声明，避免混入 UserInfo 或用户资料中的同名字段。
        var idToken = ((OidcUser) token.getPrincipal()).getIdToken();
        if (idToken == null || idToken.getExpiresAt() == null || !idToken.getExpiresAt().isAfter(Instant.now())) {
            throw AuthIdentity.invalidExternal();
        }
        String issuer = idToken.getClaimAsString("iss");
        if (!validIssuer(issuer) || !(idToken.getClaims().get("sub") instanceof String subject)
                || subject.isBlank() || subject.length() > 255 || !subject.chars().allMatch(c -> c < 128)) {
            throw AuthIdentity.invalidExternal();
        }
        return new AuthIdentity.External(issuer, subject);
    }

    private boolean validIssuer(String issuer) {
        if (issuer == null) return false;
        try {
            URI uri = URI.create(issuer);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && uri.getUserInfo() == null && uri.getQuery() == null && uri.getFragment() == null;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }
}
