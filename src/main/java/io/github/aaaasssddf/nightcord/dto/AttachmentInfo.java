package io.github.aaaasssddf.nightcord.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record AttachmentInfo(String id, String commentId, String originalName, String mediaType,
                             long byteSize, long createdAt) {
    @JsonProperty("url")
    public String url() {
        return "/api/attachments/" + id;
    }
}
