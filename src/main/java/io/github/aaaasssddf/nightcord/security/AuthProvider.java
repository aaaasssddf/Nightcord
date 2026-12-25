package io.github.aaaasssddf.nightcord.security;

import io.github.aaaasssddf.nightcord.entity.AuthIdentity;

/** 每种认证实现都声明可接受的凭据类型和认证成功后返回的身份类型。 */
@FunctionalInterface
public interface AuthProvider<C, I extends AuthIdentity> {
    I authenticate(C credentials);
}
