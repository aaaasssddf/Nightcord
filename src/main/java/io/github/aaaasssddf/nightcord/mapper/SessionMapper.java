package io.github.aaaasssddf.nightcord.mapper;

import io.github.aaaasssddf.nightcord.entity.UserEntity;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Optional;

@Mapper
public interface SessionMapper {
    @Delete("DELETE FROM user_sessions WHERE expires_at <= #{now}")
    void deleteExpired(@Param("now") long now);

    // 在一条语句中验证外部身份、账号状态和授权版本，防止并发撤销后签发旧会话。
    @Insert("""
            INSERT INTO user_sessions(token_hash, user_id, auth_version, created_at, expires_at)
            SELECT #{tokenHash}, u.id, u.auth_version, #{now}, #{expiresAt} FROM users u
            JOIN external_identities e ON e.user_id = u.id
            WHERE u.id = #{userId} AND u.enabled = TRUE AND u.auth_version = #{version}
            """)
    boolean start(@Param("userId") long userId, @Param("version") long version,
                  @Param("tokenHash") String tokenHash, @Param("now") long now, @Param("expiresAt") long expiresAt);

    @Select("""
            SELECT u.*, e.issuer, a.avatar_key FROM user_sessions s JOIN users u ON u.id = s.user_id
            JOIN external_identities e ON e.user_id = u.id
            LEFT JOIN user_avatars a ON a.user_id = u.id
            WHERE s.token_hash = #{tokenHash} AND s.expires_at > #{now} AND u.enabled = TRUE
              AND u.auth_version = s.auth_version
            """)
    Optional<UserEntity> authenticated(@Param("tokenHash") String tokenHash, @Param("now") long now);

    @Delete("DELETE FROM user_sessions WHERE token_hash = #{tokenHash}")
    void deleteToken(@Param("tokenHash") String tokenHash);

    @Delete("DELETE FROM user_sessions WHERE user_id = #{userId}")
    void deleteForUser(@Param("userId") long userId);
}
