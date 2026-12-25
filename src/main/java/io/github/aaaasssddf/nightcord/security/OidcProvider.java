package io.github.aaaasssddf.nightcord.security;

import io.github.aaaasssddf.nightcord.entity.AuthIdentity;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/** OIDC 是独立的登录方式，使用 Spring Security 已验证的 ID Token。 */
public interface OidcProvider extends AuthProvider<OAuth2AuthenticationToken, AuthIdentity.External> {
    default boolean supports(OAuth2AuthenticationToken token) {
        return token != null && token.getPrincipal() instanceof OidcUser;
    }
}
