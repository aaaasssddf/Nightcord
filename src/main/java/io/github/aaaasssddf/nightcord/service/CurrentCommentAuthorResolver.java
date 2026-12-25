package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.dto.CommentCreateRequest;
import io.github.aaaasssddf.nightcord.security.CurrentAccount;
import io.github.aaaasssddf.nightcord.security.GuestAccountProvider;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import org.springframework.stereotype.Component;

@Component
class CurrentCommentAuthorResolver implements CommentAuthorResolver {
    private final CurrentAccount currentAccount;
    private final GuestAccountProvider guests;
    private final Validator validator;

    CurrentCommentAuthorResolver(CurrentAccount currentAccount, GuestAccountProvider guests, Validator validator) {
        this.currentAccount = currentAccount;
        this.guests = guests;
        this.validator = validator;
    }

    @Override
    public Draft resolve(CommentCreateRequest input) {
        // 登录用户可能还留有上次的游客表单，忽略其中的身份字段和自定义头像。
        Draft draft = currentAccount.current()
                .map(user -> new Draft(user.id(), user.avatarKey(), new CommentCreateRequest(
                        user.nickname(), user.email(), user.website(), input.content(), input.parentId())))
                .orElseGet(() -> guestDraft(input));
        var violations = validator.validate(draft.request());
        if (!violations.isEmpty()) throw new ConstraintViolationException(violations);
        return draft;
    }

    private Draft guestDraft(CommentCreateRequest input) {
        var guest = guests.authenticate(new GuestAccountProvider.Profile(
                input.nickname(), input.email(), input.website()));
        return new Draft(null, null, new CommentCreateRequest(guest.nickname(), guest.email(), guest.website(),
                input.content(), input.parentId(), input.guestAvatar()));
    }
}
