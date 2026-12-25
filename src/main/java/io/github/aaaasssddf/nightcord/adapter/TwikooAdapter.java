package io.github.aaaasssddf.nightcord.adapter;

import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public final class TwikooAdapter implements FrontendAdapter {
    @Override public String id() { return "twikoo"; }
    @Override public List<String> publicWrites() { return List.of("/api/twikoo", "/api/twikoo/*"); }

    @Override
    public ResponseEntity<?> invalidRequest(String message) {
        // Twikoo 通过响应体的 code 字段识别失败。
        return ResponseEntity.ok(Map.of("code", "INVALID_REQUEST", "message", message));
    }
}
