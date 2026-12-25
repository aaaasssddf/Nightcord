package io.github.aaaasssddf.nightcord.repository.sql;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import io.github.aaaasssddf.nightcord.entity.Account;
import io.github.aaaasssddf.nightcord.entity.AuthIdentity;
import io.github.aaaasssddf.nightcord.entity.UserEntity;
import io.github.aaaasssddf.nightcord.exception.AccountNotFoundException;
import io.github.aaaasssddf.nightcord.mapper.AccountMapper;
import io.github.aaaasssddf.nightcord.mapper.SessionMapper;
import io.github.aaaasssddf.nightcord.repository.AccountRepository;
import io.github.aaaasssddf.nightcord.util.OpaqueTokens;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Repository
class SqlAccountRepository implements AccountRepository {
    private final AccountMapper accounts;
    private final SessionMapper sessions;

    SqlAccountRepository(AccountMapper accounts, SessionMapper sessions) {
        this.accounts = accounts;
        this.sessions = sessions;
    }

    private static String identityKey(AuthIdentity.External identity) {
        return OpaqueTokens.hash(identity.issuer() + "\0" + identity.subject());
    }

    @Override
    public Optional<AuthIdentity.Member> findIdentity(AuthIdentity.External identity) {
        return accounts.findIdentity(identityKey(identity), identity).map(UserEntity::toMember);
    }

    @Override
    @Transactional
    public AuthIdentity.Member createIdentity(AuthIdentity.External identity, String nickname, String email,
                                              String website) {
        var user = UserEntity.create(nickname, email, website, System.currentTimeMillis());
        accounts.insert(user);
        accounts.bindIdentity(identityKey(identity), identity, user.getId());
        return requireProfile(user.getId()).toMember();
    }

    private UserEntity requireProfile(long id) {
        return accounts.findProfile(id).orElseThrow(AccountNotFoundException::new);
    }

    @Override
    public Account get(long id) {
        return requireProfile(id).toAccount();
    }

    @Override
    public List<Account> list(int page, int limit) {
        if (page < 1 || limit < 1 || limit > 100) throw new IllegalArgumentException("Invalid pagination");
        return accounts.listProfiles(new Page<>(page, limit, false)).stream().map(UserEntity::toAccount).toList();
    }

    @Override
    public Account updateProfile(long id, String nickname, String website) {
        accounts.update(Wrappers.lambdaUpdate(UserEntity.class)
                .eq(UserEntity::getId, id).eq(UserEntity::getEnabled, true)
                .set(UserEntity::getNickname, nickname)
                .set(UserEntity::getWebsite, website)
                .set(UserEntity::getUpdatedAt, System.currentTimeMillis()));
        return get(id);
    }

    @Override
    public boolean startSession(long id, long version, String tokenHash, long now, long expiresAt) {
        sessions.deleteExpired(now);
        return sessions.start(id, version, tokenHash, now, expiresAt);
    }

    @Override
    public Optional<Account> authenticated(String tokenHash) {
        return sessions.authenticated(tokenHash, System.currentTimeMillis()).map(UserEntity::toAccount);
    }

    @Override
    public void endSession(String tokenHash) {
        sessions.deleteToken(tokenHash);
    }

    @Override
    @Transactional
    public void revokeAll(long id) {
        changeAccess(id, null, null);
    }

    @Override
    @Transactional
    public void changeAccess(long id, String role, Boolean enabled) {
        // 权限变更和主动撤销均需递增版本，使尚未签发会话的旧登录请求失效。
        int changed = accounts.update(Wrappers.lambdaUpdate(UserEntity.class)
                .eq(UserEntity::getId, id)
                .set(role != null, UserEntity::getUserRole, role)
                .set(enabled != null, UserEntity::getEnabled, enabled)
                .setIncrBy(UserEntity::getAuthVersion, 1)
                .set(UserEntity::getUpdatedAt, System.currentTimeMillis()));
        if (changed != 1) throw new AccountNotFoundException();
        sessions.deleteForUser(id);
    }
}
