package com.nightcord.repository;

import com.nightcord.entity.Account;
import com.nightcord.entity.AuthIdentity;

import java.util.List;
import java.util.Optional;

public interface AccountRepository {
    Optional<AuthIdentity.Member> findIdentity(AuthIdentity.External identity);

    AuthIdentity.Member createIdentity(AuthIdentity.External identity, String nickname, String email, String website);

    Account get(long id);

    List<Account> list(int page, int limit);

    Account updateProfile(long id, String nickname, String website);

    boolean startSession(long id, long version, String tokenHash, long now, long expiresAt);

    Optional<Account> authenticated(String tokenHash);

    void endSession(String tokenHash);

    void changeAccess(long id, String role, Boolean enabled);
}
