package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.dto.AttachmentInfo;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 为已选出的评论批量组装附件清单，不提供文件读写或删除操作。 */
@FunctionalInterface
public interface AttachmentMetadata {
    Map<String, List<AttachmentInfo>> metadata(Collection<String> commentIds);
}
