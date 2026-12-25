package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.dto.CommentCreateRequest;
import io.github.aaaasssddf.nightcord.dto.CommentResponse;
import io.github.aaaasssddf.nightcord.dto.CommentView;

/** 新评论统一走发布校验，历史导入和管理员审核各有独立入口。 */
public interface CommentPublisher {
    /** 原生评论同时签发本条评论的附件上传令牌。 */
    CommentResponse create(String siteKey, String articleId, CommentCreateRequest request);

    /** 兼容前端需要数字编号、父评论等展示信息，不签发上传令牌。 */
    CommentView submit(String siteKey, String articleId, CommentCreateRequest request, String rootId);
}
