package io.github.aaaasssddf.nightcord.service;

/** 只判断一条评论及其祖先是否全部公开，无需读取正文或作者信息。 */
@FunctionalInterface
interface CommentVisibility {
    boolean isVisible(String commentId);
}
