package io.github.aaaasssddf.nightcord.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.github.aaaasssddf.nightcord.exception.CommentException;

import java.util.function.Predicate;

@TableName("comments")
public class CommentEntity {
    @TableId(type = IdType.INPUT)
    private String id;
    private String pageId;
    private Long userId;
    private String parentId;
    private String rootId;
    private String nickname;
    private String email;
    private String website;
    private String content;
    private String status = CommentStatus.PENDING.name();
    private boolean pinned;
    private long createdAt;
    private long updatedAt;
    private long version;
    @TableField(exist = false)
    private String siteKey;
    @TableField(exist = false)
    private String articleId;
    @TableField(exist = false)
    private String avatarKey;

    public String getAvatarKey() {
        return avatarKey;
    }

    public void setAvatarKey(String avatarKey) {
        this.avatarKey = avatarKey;
    }

    public String getSiteKey() {
        return siteKey;
    }

    public void setSiteKey(String siteKey) {
        this.siteKey = siteKey;
    }

    public String getArticleId() {
        return articleId;
    }

    public void setArticleId(String articleId) {
        this.articleId = articleId;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getPageId() {
        return pageId;
    }

    public void setPageId(String pageId) {
        this.pageId = pageId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getParentId() {
        return parentId;
    }

    public void setParentId(String parentId) {
        this.parentId = parentId;
    }

    public String getRootId() {
        return rootId;
    }

    public void setRootId(String rootId) {
        this.rootId = rootId;
    }

    public String getNickname() {
        return nickname;
    }

    public void setNickname(String nickname) {
        this.nickname = nickname;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getWebsite() {
        return website;
    }

    public void setWebsite(String website) {
        this.website = website;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getStatus() {
        return status;
    }

    /** 仅历史记录保留来源状态。正常发布的评论从待审核开始。 */
    public static CommentEntity imported(CommentStatus sourceStatus) {
        var comment = new CommentEntity();
        comment.status = sourceStatus.name();
        return comment;
    }

    /** 状态不变时保留置顶和版本。只在通过一条回复时查询父评论的可见性。 */
    public boolean changeStatus(CommentStatus target, Predicate<String> isVisible) {
        CommentStatus previous = CommentStatus.valueOf(status);
        if (previous == target) return false;
        if (previous == CommentStatus.DELETED && target != CommentStatus.PENDING) {
            throw new CommentException("Restore the deleted comment first");
        }
        if (target == CommentStatus.PENDING && previous == CommentStatus.APPROVED) {
            throw new CommentException("Approved comments cannot be restored");
        }
        if (target == CommentStatus.APPROVED && parentId != null && !isVisible.test(parentId)) {
            throw new CommentException("Approve the parent thread first");
        }
        status = target.name();
        pinned = false;
        return true;
    }

    public boolean isPinned() {
        return pinned;
    }

    public boolean changePinned(boolean value) {
        if (value && (parentId != null || !CommentStatus.APPROVED.name().equals(status))) {
            throw new CommentException("Only approved root comments can be pinned");
        }
        if (pinned == value) return false;
        pinned = value;
        return true;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(long updatedAt) {
        this.updatedAt = updatedAt;
    }

    public long getVersion() {
        return version;
    }

    public void setVersion(long version) {
        this.version = version;
    }
}
