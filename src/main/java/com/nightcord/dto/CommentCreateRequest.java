package com.nightcord.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CommentCreateRequest(
        @NotBlank @Size(max = 100) String nickname,
        @Email @Size(max = 254) String email,
        @Size(max = 2048) String website,
        @NotBlank @Size(max = 10000) String content,
        @Size(max = 36) String parentId
) {}
