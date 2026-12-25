package io.github.aaaasssddf.nightcord.security;

import io.github.aaaasssddf.nightcord.entity.AuthIdentity;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/** 仅接受 Spring Security 的 OAuth 登录流程返回的认证结果。 */
public interface OAuthProvider extends AuthProvider<OAuth2AuthenticationToken, AuthIdentity.External> {
    default boolean supports(OAuth2AuthenticationToken token) {
        return token != null && token.getPrincipal() != null && !(token.getPrincipal() instanceof OidcUser);
    }
}
