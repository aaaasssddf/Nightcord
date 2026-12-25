package io.github.aaaasssddf.nightcord.service;

/** 上传时只校验已有凭据。 */
@FunctionalInterface
interface UploadTokenVerifier {
    boolean matches(String commentId, String token);
}
