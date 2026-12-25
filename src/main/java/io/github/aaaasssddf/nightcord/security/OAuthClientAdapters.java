package io.github.aaaasssddf.nightcord.security;

import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 按注册 ID 选择通信适配器。没有专用适配器的渠道沿用 Spring Security 的标准客户端。 */
@Component
public final class OAuthClientAdapters {
    private final Map<String, OAuthClientAdapter> active;
    private final RestClientAuthorizationCodeTokenResponseClient tokens =
            new RestClientAuthorizationCodeTokenResponseClient();
    private final DefaultOAuth2UserService users = new DefaultOAuth2UserService();

    public OAuthClientAdapters(List<OAuthClientAdapter> adapters, Optional<ClientRegistrationRepository> registrations) {
        var ids = new HashSet<String>();
        var selected = new HashMap<String, OAuthClientAdapter>();
        for (var adapter : adapters) {
            String id = adapter.registrationId();
            LoginProviders.checkRegistrationId(id);
            if (!ids.add(id)) throw new IllegalArgumentException("OAuth 客户端适配器重复注册了 " + id);

            // 未启用的渠道无需凭证。OIDC 的令牌交换和验证始终交给标准客户端。
            var client = registrations.map(repository -> repository.findByRegistrationId(id)).orElse(null);
            if (client == null || !AuthorizationGrantType.AUTHORIZATION_CODE.equals(client.getAuthorizationGrantType())
                    || LoginProviders.isOidc(client)) continue;
            adapter.validate(client);
            selected.put(id, adapter);
        }
        active = Map.copyOf(selected);
    }

    public boolean usePkce(String registrationId) {
        var adapter = registrationId == null ? null : active.get(registrationId);
        return adapter == null || adapter.usePkce();
    }

    public OAuth2AccessTokenResponse exchange(OAuth2AuthorizationCodeGrantRequest grant) {
        var adapter = active.get(grant.getClientRegistration().getRegistrationId());
        return adapter == null ? tokens.getTokenResponse(grant) : adapter.exchange(grant);
    }

    public OAuth2User loadUser(OAuth2UserRequest request) {
        var adapter = active.get(request.getClientRegistration().getRegistrationId());
        return adapter == null ? users.loadUser(request) : adapter.loadUser(request);
    }
}
