package io.github.aaaasssddf.nightcord.controller;

import io.github.aaaasssddf.nightcord.dto.CommentCreateRequest;
import io.github.aaaasssddf.nightcord.dto.CommentResponse;
import io.github.aaaasssddf.nightcord.service.CommentPublisher;
import io.github.aaaasssddf.nightcord.service.CommentQueries;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/sites/{siteKey}")
public class CommentController {
    private final CommentQueries comments;
    private final CommentPublisher publisher;
    private final CommentResponses responses;

    CommentController(CommentQueries comments, CommentPublisher publisher, CommentResponses responses) {
        this.comments = comments;
        this.publisher = publisher;
        this.responses = responses;
    }

    @GetMapping("/comments")
    public List<CommentResponse> listByKey(@PathVariable String siteKey, @RequestParam String articleId) {
        return list(siteKey, articleId);
    }

    @PostMapping("/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public CommentResponse createByKey(@PathVariable String siteKey, @RequestParam String articleId,
                                       @RequestBody CommentCreateRequest request) {
        return publisher.create(siteKey, articleId, request);
    }

    @GetMapping("/pages/{articleId}/comments")
    public List<CommentResponse> list(
            @PathVariable String siteKey,
            @PathVariable String articleId
    ) {
        return responses.list(comments.listApproved(siteKey, articleId));
    }

    @PostMapping("/pages/{articleId}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public CommentResponse create(
            @PathVariable String siteKey,
            @PathVariable String articleId,
            @RequestBody CommentCreateRequest request
    ) {
        return publisher.create(siteKey, articleId, request);
    }
}
