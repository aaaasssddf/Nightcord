package io.github.aaaasssddf.nightcord.repository;

import io.github.aaaasssddf.nightcord.entity.AuthBadge;
import io.github.aaaasssddf.nightcord.entity.AuthIdentity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class AccountRepositoryTest {
    @Autowired IdentityRepository identities;
    @Autowired AccountProfileRepository profiles;
    @Autowired SessionRepository sessions;

    @Test
    void bindsGeneratedIdsAndPaginatesById() {
        var github = new AuthIdentity.External("oauth2:github", "42");
        var qq = new AuthIdentity.External("oauth2:qq", "42");
        var first = identities.createIdentity(github, "Alice", null, null);
        var second = identities.createIdentity(qq, "Bob", null, null);

        assertThat(first.account().id()).isPositive();
        assertThat(second.account().id()).isGreaterThan(first.account().id());
        assertThat(identities.findIdentity(github)).contains(first);
        assertThat(identities.findIdentity(qq)).contains(second);
        assertThat(first.account().authProvider()).isEqualTo(AuthBadge.GITHUB);
        assertThat(second.account().authProvider()).isEqualTo(AuthBadge.QQ);
        assertThat(profiles.list(1, 1)).containsExactly(first.account());
        assertThat(profiles.list(2, 1)).containsExactly(second.account());
        assertThat(profiles.list(3, 1)).isEmpty();
    }

    @Test
    void clearingWebsiteAndChangingAccessPreserveUnrelatedColumns() {
        var external = new AuthIdentity.External("oauth2:github", "43");
        var created = identities.createIdentity(external, "Alice", "alice@example.test", "https://example.test");
        long id = created.account().id();
        var updated = profiles.updateProfile(id, "New name", null);
        assertThat(updated.website()).isNull();
        assertThat(updated.email()).isEqualTo(created.account().email());
        assertThat(updated.nickname()).isEqualTo("New name");

        profiles.changeAccess(id, "ADMIN", null);
        assertThat(profiles.get(id).enabled()).isTrue();
        profiles.changeAccess(id, null, false);
        sessions.revokeAll(id);
        var current = identities.findIdentity(external).orElseThrow();
        assertThat(current.version()).isEqualTo(created.version() + 3);
        assertThat(current.account().role()).isEqualTo("ADMIN");
        assertThat(current.account().enabled()).isFalse();
    }
}
