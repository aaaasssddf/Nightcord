package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.entity.Account;

import java.util.Map;

/** 登录后同步第三方头像。仅在头像已更新、需要重新读取账号资料时返回 true。 */
@FunctionalInterface
interface ProfileAvatarUpdater {
    boolean refresh(Account user, Map<String, Object> attributes);
}
