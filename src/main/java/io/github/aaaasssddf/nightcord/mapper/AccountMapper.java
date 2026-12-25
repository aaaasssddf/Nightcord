package io.github.aaaasssddf.nightcord.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import io.github.aaaasssddf.nightcord.entity.AuthIdentity;
import io.github.aaaasssddf.nightcord.entity.UserEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Optional;

@Mapper
public interface AccountMapper extends BaseMapper<UserEntity> {
    Optional<UserEntity> findProfile(@Param("id") long id);

    List<UserEntity> listProfiles(Page<UserEntity> page);

    Optional<UserEntity> findIdentity(@Param("key") String key, @Param("identity") AuthIdentity.External identity);

    @Insert("""
            INSERT INTO external_identities(identity_key, issuer, subject, user_id)
            VALUES (#{key}, #{identity.issuer}, #{identity.subject}, #{userId})
            """)
    void bindIdentity(@Param("key") String key, @Param("identity") AuthIdentity.External identity,
                      @Param("userId") long userId);
}
