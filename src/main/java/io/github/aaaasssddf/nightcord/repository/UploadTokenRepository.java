package io.github.aaaasssddf.nightcord.repository;

import java.util.Optional;

/** 仅保存上传凭据的摘要，审核或过期后无法再取出。 */
public interface UploadTokenRepository {
    boolean storeUploadHashIfPending(String commentId, String tokenHash);

    Optional<String> findPendingUploadHash(String commentId, long earliestCreation);
}
