package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.entity.Account;
import io.github.aaaasssddf.nightcord.entity.AuthIdentity;
import io.github.aaaasssddf.nightcord.repository.SessionRepository;
import io.github.aaaasssddf.nightcord.util.OpaqueTokens;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.Optional;

@Service
class DatabaseSessionService implements SessionService {
    private final SessionRepository sessions;
    private final long sessionMillis;

    DatabaseSessionService(SessionRepository sessions, @Value("${nightcord.auth.session-ttl}") Duration sessionTtl) {
        this.sessions = sessions;
        sessionMillis = sessionTtl.toMillis();
        if (sessionMillis <= 0) throw new IllegalArgumentException("Session TTL must be positive");
    }

    @Override
    @Transactional
    public Login issue(AuthIdentity.Member member) {
        var account = member.account();
        long now = System.currentTimeMillis();
        long expires = Math.addExact(now, sessionMillis);
        String token = OpaqueTokens.generate();
        if (!sessions.startSession(account.id(), member.version(), OpaqueTokens.hash(token), now, expires)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account changed, sign in again");
        }
        return new Login(token, expires, account);
    }

    @Override
    public Optional<Account> authenticate(String token) {
        return sessions.authenticated(OpaqueTokens.hash(token));
    }

    @Override
    public void logout(String token) {
        sessions.endSession(OpaqueTokens.hash(token));
    }

    @Override
    @Transactional
    public void revokeAll(long id) {
        sessions.revokeAll(id);
    }
}
