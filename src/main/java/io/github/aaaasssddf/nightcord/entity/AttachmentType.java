package io.github.aaaasssddf.nightcord.entity;

/** 存储策略可接收的附件类别，具体允许上传的格式由业务层检测。 */
public enum AttachmentType {
    IMAGE,
    AUDIO,
    VIDEO,
    DOCUMENT,
    ARCHIVE
}
