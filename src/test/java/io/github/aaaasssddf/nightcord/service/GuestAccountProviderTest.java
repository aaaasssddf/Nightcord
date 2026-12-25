package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.dto.CommentCreateRequest;
import io.github.aaaasssddf.nightcord.entity.Account;
import io.github.aaaasssddf.nightcord.entity.AuthBadge;
import io.github.aaaasssddf.nightcord.entity.AuthIdentity;
import io.github.aaaasssddf.nightcord.entity.CommentEntity;
import io.github.aaaasssddf.nightcord.repository.CommentRepository;
import io.github.aaaasssddf.nightcord.security.AnonymousGuestProvider;
import io.github.aaaasssddf.nightcord.security.CurrentAccount;
import io.github.aaaasssddf.nightcord.security.GuestAccountProvider;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class GuestAccountProviderTest {
    @Test
    void normalizesVisitorDetailsWithoutRequiringContactInformation() {
        var provider = new AnonymousGuestProvider();
        var input = new GuestAccountProvider.Profile("  Alex\u3000", "   ", null);
        assertThat(provider.authenticate(input)).isEqualTo(new AuthIdentity.Guest("Alex", null, null));
    }

    @Test
    void usesInjectedGuestPolicyAndValidatesItsResult() {
        var comment = create(null, profile -> new AuthIdentity.Guest("Guest " + profile.nickname(), null, null));
        assertThat(comment.getUserId()).isNull();
        assertThat(comment.getNickname()).isEqualTo("Guest Alex");
        assertThat(comment.getEmail()).isNull();
        assertThat(comment.getContent()).isEqualTo("hello");
        assertThatThrownBy(() -> create(null, profile -> new AuthIdentity.Guest(" ", null, null)))
                .isInstanceOf(ConstraintViolationException.class);
    }

    @Test
    void currentAccountBypassesGuestPolicyAndOverridesUntrustedFields() {
        var guests = mock(GuestAccountProvider.class);
        var user = new Account(7, "user@example.org", "Alice", null, "USER", true, 1, AuthBadge.GITHUB, null);
        var comment = create(user, guests);
        verifyNoInteractions(guests);
        assertThat(comment.getUserId()).isEqualTo(user.id());
        assertThat(comment.getNickname()).isEqualTo(user.nickname());
        assertThat(comment.getEmail()).isEqualTo(user.email());
        assertThat(comment.getWebsite()).isNull();
    }

    private CommentEntity create(Account user, GuestAccountProvider guests) {
        var current = mock(CurrentAccount.class);
        when(current.current()).thenReturn(Optional.ofNullable(user));
        var catalog = mock(ArticleCatalog.class);
        when(catalog.ensureSiteId("site")).thenReturn("site-id");
        when(catalog.ensurePageId("site-id", "page")).thenReturn("page-id");
        var comments = mock(CommentRepository.class);
        when(comments.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var authors = new CurrentCommentAuthorResolver(current, guests, factory.getValidator());
            CommentPublisher publisher = new CommentPublishingService(catalog, comments, authors,
                    mock(GuestAvatars.class), id -> "upload-token");
            publisher.create("site", "page", new CommentCreateRequest(
                    "Alex", "guest@example.org", "https://example.org", "hello", null));
            var saved = ArgumentCaptor.forClass(CommentEntity.class);
            verify(comments).save(saved.capture());
            return saved.getValue();
        }
    }
}
