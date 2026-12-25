package io.github.aaaasssddf.nightcord.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 附件表仅保存元数据，主键与文件存储使用同一个 UUID。 */
@TableName("attachments")
public class AttachmentEntity {
    @TableId(type = IdType.INPUT)
    private final String id;
    private final String commentId;
    private final String originalName;
    private final String mediaType;
    private final long byteSize;
    private final long createdAt;

    public AttachmentEntity(String id, String commentId, String originalName, String mediaType,
                            long byteSize, long createdAt) {
        this.id = id;
        this.commentId = commentId;
        this.originalName = originalName;
        this.mediaType = mediaType;
        this.byteSize = byteSize;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public String getCommentId() {
        return commentId;
    }

    public String getOriginalName() {
        return originalName;
    }

    public String getMediaType() {
        return mediaType;
    }

    public long getByteSize() {
        return byteSize;
    }

    public long getCreatedAt() {
        return createdAt;
    }
}
