package com.nightcord.controller;

import com.nightcord.dto.CommentResponse;
import com.nightcord.entity.CommentStatus;
import com.nightcord.service.CommentResponses;
import com.nightcord.service.CommentService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/admin/comments")
public class AdminCommentController {
    private final CommentService commentService;
    private final CommentResponses responses;

    public AdminCommentController(CommentService commentService, CommentResponses responses) {
        this.commentService = commentService;
        this.responses = responses;
    }

    @GetMapping
    public List<CommentResponse> list(@RequestParam(defaultValue = "PENDING") String status,
                                      @RequestParam(required = false) String siteKey,
                                      @RequestParam(required = false) String articleId,
                                      @RequestParam(defaultValue = "1") int page,
                                      @RequestParam(defaultValue = "20") int limit) {
        return responses.list(commentService.listForModeration(status, siteKey, articleId, page, limit));
    }

    @PatchMapping("/{id}/approve")
    public CommentResponse approve(@PathVariable String id, @RequestParam(required = false) Long expectedVersion) {
        return responses.one(commentService.approve(id, expectedVersion));
    }

    @PatchMapping("/{id}/reject")
    public CommentResponse reject(@PathVariable String id) {
        return responses.one(commentService.moderate(id, CommentStatus.REJECTED));
    }

    @PatchMapping("/{id}/spam")
    public CommentResponse spam(@PathVariable String id) {
        return responses.one(commentService.moderate(id, CommentStatus.SPAM));
    }

    @DeleteMapping("/{id}")
    public CommentResponse delete(@PathVariable String id) {
        return responses.one(commentService.moderate(id, CommentStatus.DELETED));
    }

    @PatchMapping("/{id}/restore")
    public CommentResponse restore(@PathVariable String id) {
        return responses.one(commentService.moderate(id, CommentStatus.PENDING));
    }

    @PatchMapping("/{id}/pin")
    public CommentResponse pin(@PathVariable String id) {
        return responses.one(commentService.setPinned(id, true));
    }

    @PatchMapping("/{id}/unpin")
    public CommentResponse unpin(@PathVariable String id) {
        return responses.one(commentService.setPinned(id, false));
    }
}
