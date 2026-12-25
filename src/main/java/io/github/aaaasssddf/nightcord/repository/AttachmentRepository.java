package io.github.aaaasssddf.nightcord.repository;

import io.github.aaaasssddf.nightcord.dto.AttachmentInfo;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** 附件元数据，文件内容由独立的存储策略管理。 */
public interface AttachmentRepository {
    long count(String commentId);

    void insert(AttachmentInfo info);

    Optional<AttachmentInfo> find(String id);

    List<AttachmentInfo> forComments(Collection<String> ids);

    boolean delete(String id);
}
