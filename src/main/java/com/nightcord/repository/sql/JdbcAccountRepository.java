package com.nightcord.repository.sql;

import com.nightcord.entity.Account;
import com.nightcord.entity.AuthIdentity;
import com.nightcord.repository.AccountRepository;
import com.nightcord.util.OpaqueTokens;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Types;
import java.util.List;
import java.util.Optional;

import static org.springframework.http.HttpStatus.NOT_FOUND;

@Repository
class JdbcAccountRepository implements AccountRepository {
    private static final RowMapper<Account> ACCOUNT = (rs, n) -> new Account(
            rs.getLong("id"), rs.getString("email"), rs.getString("nickname"),
            rs.getString("website"), rs.getString("user_role"), rs.getBoolean("enabled"),
            rs.getLong("created_at"));
    private final JdbcTemplate jdbc;

    JdbcAccountRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static String identityKey(AuthIdentity.External identity) {
        return OpaqueTokens.hash(identity.issuer() + "\0" + identity.subject());
    }

    @Override
    public Optional<AuthIdentity.Member> findIdentity(AuthIdentity.External identity) {
        return jdbc.query("""
                SELECT u.* FROM external_identities e JOIN users u ON u.id = e.user_id
                WHERE e.identity_key = ? AND e.issuer = ? AND e.subject = ?
                """, (rs, n) -> new AuthIdentity.Member(ACCOUNT.mapRow(rs, n), rs.getLong("auth_version")),
                identityKey(identity), identity.issuer(), identity.subject()).stream().findFirst();
    }

    @Override
    public AuthIdentity.Member createIdentity(AuthIdentity.External identity, String nickname, String email,
                                              String website) {
        long now = System.currentTimeMillis();
        var keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var insert = connection.prepareStatement("""
                    INSERT INTO users(email, nickname, website, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?)
                    """, new String[]{"id"});
            insert.setObject(1, email, Types.VARCHAR);
            insert.setString(2, nickname);
            insert.setObject(3, website, Types.VARCHAR);
            insert.setLong(4, now);
            insert.setLong(5, now);
            return insert;
        }, keys);
        long id = keys.getKey().longValue();
        jdbc.update("""
                INSERT INTO external_identities(identity_key, issuer, subject, user_id) VALUES (?, ?, ?, ?)
                """, identityKey(identity), identity.issuer(), identity.subject(), id);
        return new AuthIdentity.Member(get(id), 0);
    }

    @Override
    public Account get(long id) {
        return jdbc.query("SELECT * FROM users WHERE id = ?", ACCOUNT, id).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "User not found"));
    }

    @Override
    public List<Account> list(int page, int limit) {
        if (page < 1 || limit < 1 || limit > 100) throw new IllegalArgumentException("Invalid pagination");
        return jdbc.query("SELECT * FROM users ORDER BY id LIMIT ? OFFSET ?", ACCOUNT, limit, (page - 1L) * limit);
    }

    @Override
    public Account updateProfile(long id, String nickname, String website) {
        jdbc.update("UPDATE users SET nickname = ?, website = ?, updated_at = ? WHERE id = ? AND enabled = TRUE",
                nickname, website, System.currentTimeMillis(), id);
        return get(id);
    }

    @Override
    public boolean startSession(long id, long version, String tokenHash, long now, long expiresAt) {
        jdbc.update("DELETE FROM user_sessions WHERE expires_at <= ?", now);
        // 仅有旧密码凭据的用户无法创建或恢复第三方登录会话。
        return jdbc.update("""
                INSERT INTO user_sessions(token_hash, user_id, auth_version, created_at, expires_at)
                SELECT ?, u.id, u.auth_version, ?, ? FROM users u
                JOIN external_identities e ON e.user_id = u.id
                WHERE u.id = ? AND u.enabled = TRUE AND u.auth_version = ?
                """, tokenHash, now, expiresAt, id, version) == 1;
    }

    @Override
    public Optional<Account> authenticated(String tokenHash) {
        return jdbc.query("""
                SELECT u.* FROM user_sessions s JOIN users u ON u.id = s.user_id
                JOIN external_identities e ON e.user_id = u.id
                WHERE s.token_hash = ? AND s.expires_at > ? AND u.enabled = TRUE
                  AND u.auth_version = s.auth_version
                """, ACCOUNT, tokenHash, System.currentTimeMillis()).stream().findFirst();
    }

    @Override
    public void endSession(String tokenHash) {
        jdbc.update("DELETE FROM user_sessions WHERE token_hash = ?", tokenHash);
    }

    @Override
    public void changeAccess(long id, String role, Boolean enabled) {
        int changed = jdbc.update("""
                UPDATE users SET user_role = COALESCE(?, user_role), enabled = COALESCE(?, enabled),
                    auth_version = auth_version + 1, updated_at = ? WHERE id = ?
                """, role, enabled, System.currentTimeMillis(), id);
        if (changed != 1) throw new ResponseStatusException(NOT_FOUND, "User not found");
        clearSessions(id);
    }

    private void clearSessions(long id) {
        jdbc.update("DELETE FROM user_sessions WHERE user_id = ?", id);
    }
}
