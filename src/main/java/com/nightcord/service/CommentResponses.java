package com.nightcord.service;

import com.nightcord.dto.CommentCreateRequest;
import com.nightcord.dto.CommentResponse;
import com.nightcord.entity.CommentEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class CommentResponses {
    private final CommentService comments;
    private final AttachmentService attachments;
    private final UploadAuthorization uploads;

    public CommentResponses(CommentService comments, AttachmentService attachments, UploadAuthorization uploads) {
        this.comments = comments;
        this.attachments = attachments;
        this.uploads = uploads;
    }

    @Transactional
    public CommentResponse create(String siteKey, String articleId, CommentCreateRequest request) {
        var comment = comments.create(siteKey, articleId, request);
        return CommentResponse.from(comment, List.of(), uploads.issue(comment.getId()));
    }

    public CommentResponse one(CommentEntity item) {
        return list(List.of(item)).getFirst();
    }

    public List<CommentResponse> list(List<CommentEntity> items) {
        var files = attachments.metadata(items.stream().map(CommentEntity::getId).toList());
        return items.stream().map(c -> CommentResponse.from(c, files.getOrDefault(c.getId(), List.of()), null))
                .toList();
    }
}
