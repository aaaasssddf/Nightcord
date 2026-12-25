package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.entity.Account;
import io.github.aaaasssddf.nightcord.entity.AuthIdentity;

import java.util.Optional;

/** 无论采用哪种登录方式，会话都归属于 Nightcord 用户。 */
public interface SessionService {
    record Login(String token, long expiresAt, Account user) {}

    /** 仅当用户的授权版本仍与认证时一致时，才签发会话。 */
    Login issue(AuthIdentity.Member member);

    Optional<Account> authenticate(String token);

    void logout(String token);

    void revokeAll(long id);
}
