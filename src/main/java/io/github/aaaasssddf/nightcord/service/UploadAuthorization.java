package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.repository.UploadTokenRepository;
import io.github.aaaasssddf.nightcord.util.OpaqueTokens;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Service
class UploadAuthorization implements UploadTokenIssuer, UploadTokenVerifier {
    private static final long VALID_FOR = Duration.ofMinutes(30).toMillis();
    private final UploadTokenRepository tokens;

    UploadAuthorization(UploadTokenRepository tokens) {
        this.tokens = tokens;
    }

    @Override
    public String issue(String commentId) {
        String token = OpaqueTokens.generate();
        if (!tokens.storeUploadHashIfPending(commentId, OpaqueTokens.hash(token))) {
            throw new IllegalStateException("Cannot issue attachment token");
        }
        return token;
    }

    @Override
    public boolean matches(String commentId, String token) {
        if (token == null || token.length() != 43) return false;
        return tokens.findPendingUploadHash(commentId, System.currentTimeMillis() - VALID_FOR)
                .map(hash -> OpaqueTokens.matches(hash, token)).orElse(false);
    }
}
