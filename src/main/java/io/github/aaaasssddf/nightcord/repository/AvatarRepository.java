package io.github.aaaasssddf.nightcord.repository;

import java.util.Optional;

public interface AvatarRepository {
    Optional<byte[]> find(String key);

    void save(long userId, String key, byte[] png);

    void saveGuest(String commentId, byte[] png);

    Optional<byte[]> findVisibleGuest(String commentId);

    Optional<byte[]> findGuestForModeration(String commentId);
}
