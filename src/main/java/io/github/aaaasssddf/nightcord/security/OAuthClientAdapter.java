package io.github.aaaasssddf.nightcord.security;

import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse;
import org.springframework.security.oauth2.core.user.OAuth2User;

/** 适配某个普通 OAuth 渠道的通信协议。登录成功后的身份提取由 OAuthProvider 负责。 */
public interface OAuthClientAdapter {
    String registrationId();

    /** 只在该渠道启用时检查配置。 */
    default void validate(ClientRegistration client) {}

    default boolean usePkce() {
        return true;
    }

    OAuth2AccessTokenResponse exchange(OAuth2AuthorizationCodeGrantRequest grant);

    OAuth2User loadUser(OAuth2UserRequest request);
}
