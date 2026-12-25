package io.github.aaaasssddf.nightcord.repository;

import io.github.aaaasssddf.nightcord.entity.Account;

import java.util.List;

/** 用户资料管理及管理员对账户权限的修改。 */
public interface AccountProfileRepository {
    Account get(long id);

    List<Account> list(int page, int limit);

    Account updateProfile(long id, String nickname, String website);

    void changeAccess(long id, String role, Boolean enabled);
}
