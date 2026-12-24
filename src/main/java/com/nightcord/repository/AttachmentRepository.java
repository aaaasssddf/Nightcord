package com.nightcord.repository;

import com.nightcord.dto.AttachmentInfo;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AttachmentRepository {
    boolean storeUploadHashIfPending(String commentId, String tokenHash);

    Optional<String> findPendingUploadHash(String commentId, long earliestCreation);

    boolean lockComment(String commentId);

    long count(String commentId);

    void insert(AttachmentInfo info);

    Optional<AttachmentInfo> find(String id);

    List<AttachmentInfo> forComments(Collection<String> ids);

    boolean delete(String id);
}
