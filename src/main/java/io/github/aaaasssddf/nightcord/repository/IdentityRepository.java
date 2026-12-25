package io.github.aaaasssddf.nightcord.repository;

import io.github.aaaasssddf.nightcord.entity.Account;
import io.github.aaaasssddf.nightcord.entity.AuthIdentity;

import java.util.Optional;

/** 认证时查找或创建外部身份，头像更新后可以重新读取账户。 */
public interface IdentityRepository {
    Optional<AuthIdentity.Member> findIdentity(AuthIdentity.External identity);

    AuthIdentity.Member createIdentity(AuthIdentity.External identity, String nickname, String email, String website);

    Account get(long id);
}
