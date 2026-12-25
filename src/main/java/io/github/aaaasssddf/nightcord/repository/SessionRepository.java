package io.github.aaaasssddf.nightcord.repository;

import io.github.aaaasssddf.nightcord.entity.Account;

import java.util.Optional;

/** 会话只持久化令牌摘要，撤销时同时使旧版本的登录请求失效。 */
public interface SessionRepository {
    boolean startSession(long id, long version, String tokenHash, long now, long expiresAt);

    Optional<Account> authenticated(String tokenHash);

    void endSession(String tokenHash);

    void revokeAll(long id);
}
