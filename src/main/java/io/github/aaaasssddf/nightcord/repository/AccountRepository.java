package io.github.aaaasssddf.nightcord.repository;

/** 账户存储的完整契约。资料、身份和会话服务分别注入各自需要的父接口。 */
public interface AccountRepository extends AccountProfileRepository, IdentityRepository, SessionRepository {
}
