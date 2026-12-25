package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.entity.AuthIdentity;
import io.github.aaaasssddf.nightcord.repository.AccountRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class AuthProviderIntegrationTest {
    @Autowired AuthService auth;
    @Autowired SessionService sessions;
    @Autowired AccountRepository accounts;
    @Autowired JdbcTemplate jdbc;

    private static final String EMAIL = "existing@example.test";

    private OAuth2AuthenticationToken oauth(String registration) {
        var user = new DefaultOAuth2User(List.of(), Map.of("id", 10, "email", EMAIL), "id");
        return new OAuth2AuthenticationToken(user, List.of(), registration);
    }

    private OAuth2AuthenticationToken oidc(String issuer) {
        var now = Instant.now();
        var idToken = new OidcIdToken("test-id", now, now.plusSeconds(120),
                Map.of("iss", issuer, "sub", "10", "email", EMAIL));
        return new OAuth2AuthenticationToken(new DefaultOidcUser(List.of(), idToken), List.of(), "example");
    }

    @Test
    @Transactional
    void authenticatedSubjectIsScopedToItsIssuerRegardlessOfEmail() {
        String issuer = "https://issuer.example.test";
        var first = auth.login(oauth("github"));
        var second = auth.login(oauth("other"));
        var third = auth.login(oidc(issuer));
        var fourth = auth.login(oidc("https://another.example.test"));
        assertThat(List.of(first, second, third, fourth)).extracting(s -> s.user().id())
                .doesNotHaveDuplicates();
        assertThat(auth.login(oidc(issuer)).user().id()).isEqualTo(third.user().id());
        assertThat(sessions.authenticate(first.token())).contains(first.user());
        assertThat(sessions.authenticate(third.token())).contains(third.user());
        assertThat(accounts.list(1, 10)).hasSize(4);
    }

    @Test
    @Transactional
    void untrustedPrincipalsCannotCreateProfilesOrSessions() {
        for (var token : List.of(oauth("github"), oidc("https://issuer.example.test"))) {
            token.setAuthenticated(false);
            assertThatThrownBy(() -> auth.login(token)).isInstanceOf(ResponseStatusException.class);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_sessions", Integer.class)).isZero();
        assertThat(accounts.list(1, 10)).isEmpty();
    }

    @Test
    void failureIssuingFirstSessionRollsBackAuthorAndExternalBinding() {
        jdbc.execute("""
                CREATE TEMP TRIGGER reject_first_session BEFORE INSERT ON user_sessions
                BEGIN SELECT RAISE(ABORT, 'simulated session write failure'); END
                """);
        try {
            assertThatThrownBy(() -> auth.login(oauth("rollback")))
                    .isInstanceOf(DataAccessException.class).hasMessageContaining("simulated session write failure");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email = ?", Integer.class, EMAIL)).isZero();
            assertThat(accounts.findIdentity(new AuthIdentity.External("oauth2:rollback", "10"))).isEmpty();
        } finally {
            jdbc.execute("DROP TRIGGER reject_first_session");
        }
    }
}
