package io.github.aaaasssddf.nightcord.repository;

/** 在当前事务中锁定评论并递增版本，令并发审核能发现附件变动。 */
public interface CommentWriteLock {
    boolean lockComment(String commentId);
}
