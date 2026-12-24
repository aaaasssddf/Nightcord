package com.nightcord.controller;

import com.nightcord.dto.CommentCreateRequest;
import com.nightcord.dto.CommentResponse;
import com.nightcord.service.CommentResponses;
import com.nightcord.service.CommentService;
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
    private final CommentService commentService;
    private final CommentResponses responses;

    public CommentController(CommentService commentService, CommentResponses responses) {
        this.commentService = commentService;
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
        return responses.create(siteKey, articleId, request);
    }

    @GetMapping("/pages/{articleId}/comments")
    public List<CommentResponse> list(
            @PathVariable String siteKey,
            @PathVariable String articleId
    ) {
        return responses.list(commentService.listApproved(siteKey, articleId));
    }

    @PostMapping("/pages/{articleId}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public CommentResponse create(
            @PathVariable String siteKey,
            @PathVariable String articleId,
            @RequestBody CommentCreateRequest request
    ) {
        return responses.create(siteKey, articleId, request);
    }
}
