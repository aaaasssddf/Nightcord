package io.github.aaaasssddf.nightcord.security;

import io.github.aaaasssddf.nightcord.entity.AuthIdentity;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExternalProviderTest {
    private static final String ISSUER = "https://login.example.test/tenant/";
    private final OAuthProvider oauth = new DefaultOAuthProvider();
    private final OidcProvider oidc = new DefaultOidcProvider();

    @Test
    void oauthUsesConfiguredNameAttributeAndScopesIdsToRegistration() {
        var user = new DefaultOAuth2User(List.of(), Map.of("id", 42, "login", "Alice"), "id");
        var first = new OAuth2AuthenticationToken(user, List.of(), "github");
        var second = new OAuth2AuthenticationToken(user, List.of(), "other");
        assertThat(oauth.authenticate(first)).isEqualTo(new AuthIdentity.External("oauth2:github", "42"));
        assertThat(oauth.authenticate(second)).isEqualTo(new AuthIdentity.External("oauth2:other", "42"));
        assertThat(oidc.supports(first)).isFalse();
        rejected(oidc, first);
        first.setAuthenticated(false);
        rejected(oauth, first);
    }

    @Test
    void oidcReadsIdTokenIdentityRegardlessOfRegistrationNameOrDisplayName() {
        var token = oidcToken(ISSUER, "subject-12", Instant.now().plusSeconds(60));
        assertThat(token.getPrincipal().getName()).isEqualTo("alias");
        assertThat(oidc.authenticate(token)).isEqualTo(new AuthIdentity.External(ISSUER, "subject-12"));
        assertThat(oauth.supports(token)).isFalse();
        rejected(oauth, token);
        token.setAuthenticated(false);
        rejected(oidc, token);
    }

    @Test
    void expiredOrMalformedOidcIdentitiesCannotFallBackToOAuth() {
        var validUntil = Instant.now().plusSeconds(60);
        for (var token : List.of(oidcToken(ISSUER, "subject-12", Instant.now().minusSeconds(5)),
                oidcToken(ISSUER, " ", validUntil), oidcToken("oauth2:github", "42", validUntil),
                oidcToken("https://example.test/#invalid", "42", validUntil))) {
            assertThat(oidc.supports(token)).isTrue();
            rejected(oidc, token);
            rejected(oauth, token);
        }
    }

    private OAuth2AuthenticationToken oidcToken(String issuer, String subject, Instant expires) {
        var idToken = new OidcIdToken("test-id", expires.minusSeconds(120), expires,
                Map.of("iss", issuer, "sub", subject));
        var info = new OidcUserInfo(Map.of("preferred_username", "alias", "iss", "https://other.example.test/"));
        var user = new DefaultOidcUser(List.of(), idToken, info, "preferred_username");
        return new OAuth2AuthenticationToken(user, List.of(), "tenant");
    }

    private void rejected(AuthProvider<OAuth2AuthenticationToken, AuthIdentity.External> provider,
                          OAuth2AuthenticationToken token) {
        assertThatThrownBy(() -> provider.authenticate(token))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }
}
