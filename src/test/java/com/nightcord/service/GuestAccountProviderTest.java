package com.nightcord.service;

import com.nightcord.dto.CommentCreateRequest;
import com.nightcord.entity.Account;
import com.nightcord.entity.AuthIdentity;
import com.nightcord.entity.CommentEntity;
import com.nightcord.repository.CommentRepository;
import com.nightcord.repository.PageRepository;
import com.nightcord.repository.SiteRepository;
import com.nightcord.security.AnonymousGuestProvider;
import com.nightcord.security.CurrentAccount;
import com.nightcord.security.GuestAccountProvider;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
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
        var user = new Account(7, "user@example.org", "Alice", null, "USER", true, 1);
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
        var sites = mock(SiteRepository.class);
        var pages = mock(PageRepository.class);
        var comments = mock(CommentRepository.class);
        when(sites.save(any())).thenAnswer(returnsFirstArg());
        when(pages.save(any())).thenAnswer(returnsFirstArg());
        when(comments.save(any())).thenAnswer(returnsFirstArg());
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var service = new CommentService(sites, pages, comments, current, guests, factory.getValidator());
            return service.create("site", "page", new CommentCreateRequest(
                    "Alex", "guest@example.org", "https://example.org", "hello", null));
        }
    }
}
