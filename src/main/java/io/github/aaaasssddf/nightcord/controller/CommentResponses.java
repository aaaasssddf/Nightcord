package io.github.aaaasssddf.nightcord.controller;

import io.github.aaaasssddf.nightcord.dto.CommentResponse;
import io.github.aaaasssddf.nightcord.entity.CommentEntity;
import io.github.aaaasssddf.nightcord.service.AttachmentMetadata;
import org.springframework.stereotype.Component;

import java.util.List;

/** 原生评论和管理端共用的只读响应组装器，按批次补充附件清单。 */
@Component
class CommentResponses {
    private final AttachmentMetadata attachments;

    CommentResponses(AttachmentMetadata attachments) {
        this.attachments = attachments;
    }

    CommentResponse one(CommentEntity item) {
        return list(List.of(item)).getFirst();
    }

    List<CommentResponse> list(List<CommentEntity> items) {
        var files = attachments.metadata(items.stream().map(CommentEntity::getId).toList());
        return items.stream().map(c -> CommentResponse.from(c, files.getOrDefault(c.getId(), List.of()), null))
                .toList();
    }
}
