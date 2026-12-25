package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.dto.CommentCreateRequest;

/** 先从可信身份确定作者，再校验实际需要保存的发言资料。 */
@FunctionalInterface
interface CommentAuthorResolver {
    record Draft(Long userId, String avatarKey, CommentCreateRequest request) {}

    Draft resolve(CommentCreateRequest input);
}
