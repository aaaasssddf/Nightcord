package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.entity.AuthIdentity;
import io.github.aaaasssddf.nightcord.repository.AccountRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class DatabaseSessionServiceTest {
    @Autowired private SessionService sessions;
    @Autowired private AccountRepository accounts;

    @Test
    void revocationAlsoInvalidatesSignInsStillInProgressForThatAccount() {
        var member = accounts.createIdentity(new AuthIdentity.External("oauth2:github", "10"), "Alice", null, null);
        var bob = accounts.createIdentity(new AuthIdentity.External("oauth2:github", "11"), "Bob", null, null);
        var aliceSession = sessions.issue(member);
        var bobSession = sessions.issue(bob);

        sessions.revokeAll(member.account().id());
        assertThat(sessions.authenticate(aliceSession.token())).isEmpty();
        assertThat(sessions.authenticate(bobSession.token())).contains(bob.account());

        // 模拟第二次登录在 revokeAll 调用前已读取用户资料，但还未签发令牌的情况。
        assertThatExceptionOfType(ResponseStatusException.class)
                .isThrownBy(() -> sessions.issue(member))
                .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }
}
