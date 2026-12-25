package io.github.aaaasssddf.nightcord.service;

/** 发布前校验游客头像，评论保存后在同一事务中关联缩略图。 */
interface GuestAvatars {
    /** 未提交头像时返回 null。 */
    byte[] prepareGuest(String data);

    void saveGuest(String commentId, byte[] png);
}
