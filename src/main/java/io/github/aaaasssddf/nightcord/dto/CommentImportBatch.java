package io.github.aaaasssddf.nightcord.dto;

import io.github.aaaasssddf.nightcord.entity.CommentStatus;
import jakarta.validation.constraints.Email;

import java.util.Map;

/** 导入请求解析后的统一数据格式，供导入服务使用。 */
public record CommentImportBatch(String siteKey, String source, boolean dryRun, Map<String, Entry> entries) {
    public record Entry(String externalId, String articleId, String parentId, String rootId, String nickname,
                        @Email String email, String website, String content, CommentStatus status,
                        Long createdAt, Long updatedAt) {}
}
