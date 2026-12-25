package io.github.aaaasssddf.nightcord.service;

/** 在新评论的发布事务中签发附件上传令牌。 */
@FunctionalInterface
interface UploadTokenIssuer {
    String issue(String commentId);
}
