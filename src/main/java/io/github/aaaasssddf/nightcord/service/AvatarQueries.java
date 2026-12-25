package io.github.aaaasssddf.nightcord.service;

import java.util.Optional;
import java.util.UUID;

/** 账号头像按图片编号读取，游客头像按评论编号和可见范围读取。 */
public interface AvatarQueries {
    Optional<byte[]> find(UUID key);

    Optional<byte[]> findVisibleGuest(UUID commentId);

    Optional<byte[]> findGuestForModeration(UUID commentId);
}
