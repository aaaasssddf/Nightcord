package io.github.aaaasssddf.nightcord.security;

import io.github.aaaasssddf.nightcord.entity.AuthIdentity;
import org.springframework.stereotype.Component;

@Component
public class AnonymousGuestProvider implements GuestAccountProvider {
    @Override
    public AuthIdentity.Guest authenticate(Profile profile) {
        return new AuthIdentity.Guest(clean(profile.nickname()), clean(profile.email()), clean(profile.website()));
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
