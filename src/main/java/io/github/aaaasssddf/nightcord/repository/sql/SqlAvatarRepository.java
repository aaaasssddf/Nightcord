package io.github.aaaasssddf.nightcord.repository.sql;

import io.github.aaaasssddf.nightcord.mapper.AvatarMapper;
import io.github.aaaasssddf.nightcord.repository.AvatarRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Repository
class SqlAvatarRepository implements AvatarRepository {
    private final AvatarMapper mapper;

    SqlAvatarRepository(AvatarMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<byte[]> find(String key) {
        return bytes(mapper.findByKey(key));
    }

    @Override
    @Transactional
    public void save(long userId, String key, byte[] png) {
        // 在同一事务内替换头像，插入失败时旧头像仍可用。
        mapper.deleteByUserId(userId);
        mapper.insertUser(userId, key, png);
    }

    @Override
    public void saveGuest(String commentId, byte[] png) {
        mapper.insertGuest(commentId, png);
    }

    @Override
    public Optional<byte[]> findVisibleGuest(String commentId) {
        return bytes(mapper.findVisibleGuest(commentId));
    }

    @Override
    public Optional<byte[]> findGuestForModeration(String commentId) {
        return bytes(mapper.findGuestForModeration(commentId));
    }

    private static Optional<byte[]> bytes(AvatarMapper.Image image) {
        return Optional.ofNullable(image).map(AvatarMapper.Image::data);
    }
}
