package io.github.aaaasssddf.nightcord.security;

import io.github.aaaasssddf.nightcord.entity.AuthIdentity;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class DefaultOAuthProvider implements OAuthProvider {
    @Override
    public AuthIdentity.External authenticate(OAuth2AuthenticationToken token) {
        if (!supports(token) || !token.isAuthenticated()) throw AuthIdentity.invalidExternal();

        // 将 user-name-attribute 设为平台提供的稳定用户标识，例如 GitHub 的数字 id。
        String registration = token.getAuthorizedClientRegistrationId();
        String subject = token.getPrincipal().getName();
        if (!StringUtils.hasText(registration) || !StringUtils.hasText(subject)) throw AuthIdentity.invalidExternal();
        return new AuthIdentity.External("oauth2:" + registration, subject);
    }
}
