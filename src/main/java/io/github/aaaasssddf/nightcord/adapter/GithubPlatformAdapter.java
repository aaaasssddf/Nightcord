package io.github.aaaasssddf.nightcord.adapter;

import io.github.aaaasssddf.nightcord.entity.AuthBadge;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.List;

@Component
public class GithubPlatformAdapter implements LoginPlatformAdapter {
    @Override
    public AuthBadge badge() {
        return AuthBadge.GITHUB;
    }

    @Override
    public List<String> avatarFields() {
        return List.of("avatar_url");
    }

    @Override
    public URI trustedAvatar(URI candidate) {
        if (!"https".equalsIgnoreCase(candidate.getScheme())
                || !candidate.getHost().matches("avatars[0-3]?\\.githubusercontent\\.com")
                || !candidate.getRawPath().matches("/u/[0-9]+")) return null;
        // 只取小图，不透传外部查询参数。
        return URI.create("https://avatars.githubusercontent.com" + candidate.getRawPath() + "?s=128");
    }
}
