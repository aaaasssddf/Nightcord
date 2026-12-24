package com.nightcord.service;

import com.nightcord.repository.AttachmentRepository;
import com.nightcord.util.OpaqueTokens;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Service
public class UploadAuthorization {
    private static final long VALID_FOR = Duration.ofMinutes(30).toMillis();
    private final AttachmentRepository attachments;

    public UploadAuthorization(AttachmentRepository attachments) {
        this.attachments = attachments;
    }

    String issue(String commentId) {
        String token = OpaqueTokens.generate();
        if (!attachments.storeUploadHashIfPending(commentId, OpaqueTokens.hash(token))) {
            throw new IllegalStateException("Cannot issue attachment token");
        }
        return token;
    }

    public boolean matches(String commentId, String token) {
        if (token == null || token.length() != 43) return false;
        return attachments.findPendingUploadHash(commentId, System.currentTimeMillis() - VALID_FOR)
                .map(hash -> OpaqueTokens.matches(hash, token)).orElse(false);
    }
}
