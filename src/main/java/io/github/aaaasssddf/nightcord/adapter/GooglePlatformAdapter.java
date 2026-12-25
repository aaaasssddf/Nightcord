package io.github.aaaasssddf.nightcord.adapter;

import io.github.aaaasssddf.nightcord.entity.AuthBadge;
import org.springframework.stereotype.Component;

@Component
public class GooglePlatformAdapter implements LoginPlatformAdapter {
    @Override
    public AuthBadge badge() {
        return AuthBadge.GOOGLE;
    }

    @Override
    public String issuer() {
        return "https://accounts.google.com";
    }
}
