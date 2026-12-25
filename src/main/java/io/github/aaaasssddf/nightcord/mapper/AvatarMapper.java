package io.github.aaaasssddf.nightcord.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AvatarMapper {
    // 用单行结果包装二进制列，避免 MyBatis 将 byte[] 返回值当成多行数组。
    record Image(byte[] data) {}

    Image findByKey(@Param("key") String key);

    void deleteByUserId(@Param("userId") long userId);

    void insertUser(@Param("userId") long userId, @Param("key") String key, @Param("png") byte[] png);

    void insertGuest(@Param("commentId") String commentId, @Param("png") byte[] png);

    Image findVisibleGuest(@Param("commentId") String commentId);

    Image findGuestForModeration(@Param("commentId") String commentId);
}
