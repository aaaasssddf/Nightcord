package io.github.aaaasssddf.nightcord.entity;

import io.github.aaaasssddf.nightcord.exception.CommentException;
import org.junit.jupiter.api.Test;

import static io.github.aaaasssddf.nightcord.entity.CommentStatus.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommentEntityTest {
    @Test
    void approvalIsIdempotentAndLeavingApprovedClearsPin() {
        var comment = new CommentEntity();
        assertThat(comment.getStatus()).isEqualTo("PENDING");
        assertThatThrownBy(() -> comment.changePinned(true)).isInstanceOf(CommentException.class);
        assertThat(comment.changeStatus(APPROVED, id -> false)).isTrue();
        assertThat(comment.changePinned(true)).isTrue();
        assertThat(comment.changeStatus(APPROVED, id -> false)).isFalse();
        assertThat(comment.changePinned(true)).isFalse();
        assertThat(comment.isPinned()).isTrue();
        assertThatThrownBy(() -> comment.changeStatus(PENDING, id -> true)).isInstanceOf(CommentException.class);
        assertThat(comment.isPinned()).isTrue();
        assertThat(comment.changeStatus(SPAM, id -> true)).isTrue();
        assertThat(comment.isPinned()).isFalse();
    }

    @Test
    void replyNeedsAVisibleParentAndCannotBePinned() {
        var reply = new CommentEntity();
        reply.setParentId("parent");
        assertThatThrownBy(() -> reply.changeStatus(APPROVED, id -> false)).isInstanceOf(CommentException.class);
        assertThat(reply.getStatus()).isEqualTo("PENDING");
        assertThat(reply.changeStatus(APPROVED, "parent"::equals)).isTrue();
        assertThatThrownBy(() -> reply.changePinned(true)).isInstanceOf(CommentException.class);
        assertThat(reply.isPinned()).isFalse();
    }

    @Test
    void importedDeletionMustBeRestoredBeforeApproval() {
        var comment = CommentEntity.imported(DELETED);
        assertThatThrownBy(() -> comment.changeStatus(APPROVED, id -> true)).isInstanceOf(CommentException.class);
        assertThat(comment.getStatus()).isEqualTo("DELETED");
        assertThat(comment.changeStatus(PENDING, id -> true)).isTrue();
        assertThat(comment.changeStatus(APPROVED, id -> true)).isTrue();
    }
}
