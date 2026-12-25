package io.github.aaaasssddf.nightcord.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OAuthClientAdaptersTest {
    private record SampleClient(String registrationId) implements OAuthClientAdapter {
        @Override
        public OAuth2AccessTokenResponse exchange(OAuth2AuthorizationCodeGrantRequest grant) {
            return OAuth2AccessTokenResponse.withToken("test-" + registrationId)
                    .tokenType(OAuth2AccessToken.TokenType.BEARER).build();
        }

        @Override
        public OAuth2User loadUser(OAuth2UserRequest request) {
            return new DefaultOAuth2User(List.of(), Map.of("id", registrationId + "-42"), "id");
        }
    }

    private ClientRegistration.Builder registration(String id) {
        return ClientRegistration.withRegistrationId(id).clientId("client").clientSecret("test-value")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .authorizationUri("https://example.test/authorize").tokenUri("https://example.test/token")
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}").scope("read");
    }

    @Test
    void delegatesBothStepsByRegistrationId() {
        var client = registration("sample").build();
        var registrations = new InMemoryClientRegistrationRepository(registration("other").build(), client);
        var adapters = new OAuthClientAdapters(List.of(new SampleClient("other"), new SampleClient("sample")),
                Optional.of(registrations));
        var grant = mock(OAuth2AuthorizationCodeGrantRequest.class);
        when(grant.getClientRegistration()).thenReturn(client);
        var token = adapters.exchange(grant).getAccessToken();
        assertThat(token.getTokenValue()).isEqualTo("test-sample");
        assertThat(adapters.loadUser(new OAuth2UserRequest(client, token)).getName()).isEqualTo("sample-42");
        assertThat(adapters.usePkce("sample")).isTrue();
    }

    @Test
    void rejectsInvalidAndDuplicateIdsEvenWhenLoginIsDisabled() {
        assertThatThrownBy(() -> new OAuthClientAdapters(List.of(new SampleClient("bad/id")), Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OAuthClientAdapters(
                List.of(new SampleClient("sample"), new SampleClient("sample")), Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("sample");
    }

    @Test
    void onlyEnablesQqOverridesForAnActiveOAuthRegistration() {
        var qq = new QqOAuthClient();
        var missingKey = registration("qq").clientSecret("${QQ_APP_KEY}").build();
        assertThatThrownBy(() -> new OAuthClientAdapters(List.of(qq),
                Optional.of(new InMemoryClientRegistrationRepository(missingKey))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("QQ_APP_KEY");
        var active = new OAuthClientAdapters(List.of(qq),
                Optional.of(new InMemoryClientRegistrationRepository(registration("qq").build())));
        assertThat(active.usePkce("qq")).isFalse();
        assertThat(active.usePkce("other")).isTrue();
        var oidc = registration("qq").scope("openid").jwkSetUri("https://example.test/keys").build();
        var standard = new OAuthClientAdapters(List.of(qq), Optional.of(new InMemoryClientRegistrationRepository(oidc)));
        assertThat(standard.usePkce("qq")).isTrue();
    }
}
