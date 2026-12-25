package io.github.aaaasssddf.nightcord.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** users 表的持久化模型。对外只返回 Account，授权版本仅在登录校验中使用。 */
@TableName("users")
public class UserEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String email;
    private String nickname;
    private String website;
    private String userRole;
    private Boolean enabled;
    private Long authVersion;
    private long createdAt;
    private long updatedAt;

    @TableField(exist = false)
    private String issuer;
    @TableField(exist = false)
    private String avatarKey;

    public static UserEntity create(String nickname, String email, String website, long now) {
        var user = new UserEntity();
        user.nickname = nickname;
        user.email = email;
        user.website = website;
        user.createdAt = now;
        user.updatedAt = now;
        // 角色、启用状态和授权版本留空，初始值统一由数据库指定。
        return user;
    }

    public Account toAccount() {
        return new Account(id, email, nickname, website, userRole, enabled, createdAt,
                AuthBadge.fromIssuer(issuer), avatarKey);
    }

    public AuthIdentity.Member toMember() {
        return new AuthIdentity.Member(toAccount(), authVersion);
    }

    public Long getId() {
        return id;
    }

    public String getNickname() {
        return nickname;
    }

    public String getWebsite() {
        return website;
    }

    public String getUserRole() {
        return userRole;
    }

    public Boolean getEnabled() {
        return enabled;
    }

    public Long getAuthVersion() {
        return authVersion;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }
}
