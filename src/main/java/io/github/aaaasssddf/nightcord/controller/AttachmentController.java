package io.github.aaaasssddf.nightcord.controller;

import io.github.aaaasssddf.nightcord.dto.AttachmentInfo;
import io.github.aaaasssddf.nightcord.service.AttachmentService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URI;
import java.util.UUID;

@RestController
public class AttachmentController {
    private final AttachmentService attachments;

    public AttachmentController(AttachmentService attachments) {
        this.attachments = attachments;
    }

    @PostMapping(value = "/api/comments/{id}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<AttachmentInfo> upload(
            @PathVariable String id, @RequestParam MultipartFile file,
            @RequestHeader(value = "X-Upload-Token", required = false) String token,
            HttpServletRequest request) throws IOException {
        var info = attachments.upload(id, file, token, request.isUserInRole("ADMIN"));
        return ResponseEntity.created(URI.create(info.url())).body(info);
    }

    @GetMapping({"/api/attachments/{id}", "/api/admin/attachments/{id}"})
    public ResponseEntity<Resource> download(@PathVariable UUID id, HttpServletRequest request) throws IOException {
        var download = attachments.download(id, request.isUserInRole("ADMIN"));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(download.info().mediaType()))
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; img-src 'self'; media-src 'self'; sandbox")
                .body(download.content());
    }

    @DeleteMapping("/api/admin/attachments/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        attachments.delete(id);
    }
}
