package io.github.aaaasssddf.nightcord.repository.sql;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import io.github.aaaasssddf.nightcord.dto.AttachmentInfo;
import io.github.aaaasssddf.nightcord.entity.AttachmentEntity;
import io.github.aaaasssddf.nightcord.mapper.AttachmentMapper;
import io.github.aaaasssddf.nightcord.repository.AttachmentRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
class SqlAttachmentRepository implements AttachmentRepository {
    private final AttachmentMapper mapper;

    SqlAttachmentRepository(AttachmentMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public long count(String commentId) {
        return mapper.selectCount(Wrappers.lambdaQuery(AttachmentEntity.class)
                .eq(AttachmentEntity::getCommentId, commentId));
    }

    @Override
    public void insert(AttachmentInfo info) {
        mapper.insert(new AttachmentEntity(info.id(), info.commentId(), info.originalName(), info.mediaType(),
                info.byteSize(), info.createdAt()));
    }

    @Override
    public Optional<AttachmentInfo> find(String id) {
        return Optional.ofNullable(mapper.selectById(id)).map(SqlAttachmentRepository::toInfo);
    }

    @Override
    public List<AttachmentInfo> forComments(Collection<String> ids) {
        if (ids.isEmpty()) return List.of();
        return mapper.selectList(Wrappers.lambdaQuery(AttachmentEntity.class)
                        .in(AttachmentEntity::getCommentId, ids)
                        .orderByAsc(AttachmentEntity::getCommentId, AttachmentEntity::getCreatedAt, AttachmentEntity::getId))
                .stream().map(SqlAttachmentRepository::toInfo).toList();
    }

    @Override
    public boolean delete(String id) {
        return mapper.deleteById(id) == 1;
    }

    private static AttachmentInfo toInfo(AttachmentEntity row) {
        return new AttachmentInfo(row.getId(), row.getCommentId(), row.getOriginalName(), row.getMediaType(),
                row.getByteSize(), row.getCreatedAt());
    }
}
