package io.github.aaaasssddf.nightcord.adapter;

import io.github.aaaasssddf.nightcord.entity.AuthBadge;
import io.github.aaaasssddf.nightcord.security.LoginProviders;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 渠道注册 ID 用于选择登录按钮，持久化的签发方用于识别历史账号和评论。 */
@Component
public final class LoginPlatforms implements AuthBadgeResolver {
    public static final String ICON_ROOT = "/artalk/icons/";
    private static final Set<String> RESERVED = Set.of("guest", "unknown", "oauth2", "oidc");
    private final Map<String, LoginPlatformAdapter> registrations = new HashMap<>();
    private final Map<String, LoginPlatformAdapter> issuers = new HashMap<>();
    private final Map<String, LoginPlatformAdapter> badges = new HashMap<>();

    public LoginPlatforms(List<LoginPlatformAdapter> adapters) {
        for (var adapter : adapters) {
            String code = adapter.badge().code();
            if (RESERVED.contains(code) || !adapter.loginIcon().matches("[a-zA-Z0-9_-]+\\.(svg|png)")) {
                throw new IllegalArgumentException("登录平台使用了保留标识或非法图标名: " + code);
            }
            register(registrations, adapter.registrationId(), adapter);
            register(issuers, adapter.issuer(), adapter);
            register(badges, code, adapter);
        }
    }

    private static void register(Map<String, LoginPlatformAdapter> index, String key, LoginPlatformAdapter adapter) {
        if (key == null || key.isBlank() || index.putIfAbsent(key, adapter) != null) {
            throw new IllegalArgumentException("登录平台标识为空或重复: " + key);
        }
    }

    public record Button(String name, String actionLabel, String icon) {}

    public Button button(LoginProviders.Option option) {
        var platform = registrations.get(option.id());
        if (platform == null) {
            String icon = "OIDC".equals(option.protocol()) ? "oidc.svg" : "oauth2.svg";
            return new Button(option.name(), option.name(), ICON_ROOT + icon);
        }
        return new Button(platform.badge().name(), platform.actionLabel(), ICON_ROOT + platform.loginIcon());
    }

    @Override
    public AuthBadge badgeForIssuer(String issuer) {
        var platform = issuers.get(issuer);
        if (platform != null) return platform.badge();
        if (issuer != null && issuer.startsWith("oauth2:")) return AuthBadge.OAUTH2;
        if (issuer != null && issuer.startsWith("https://")) return AuthBadge.OIDC;
        return AuthBadge.UNKNOWN;
    }

    public List<URI> avatarSources(AuthBadge badge, Map<String, Object> attributes) {
        var platform = badges.get(badge.code());
        if (platform == null) return List.of();
        return platform.avatarFields().stream()
                .map(field -> trusted(platform, attributes.get(field)))
                .filter(Objects::nonNull).distinct().toList();
    }

    private static URI trusted(LoginPlatformAdapter platform, Object value) {
        if (!(value instanceof String url) || url.isBlank() || url.length() > 2048) return null;
        try {
            URI candidate = URI.create(url);
            if (!validAuthority(candidate) || !("https".equalsIgnoreCase(candidate.getScheme())
                    || "http".equalsIgnoreCase(candidate.getScheme()))) return null;
            URI result = platform.trustedAvatar(candidate);
            return result != null && validAuthority(result) && "https".equalsIgnoreCase(result.getScheme())
                    ? result : null;
        } catch (IllegalArgumentException invalid) {
            // 无效的头像地址不影响登录。
            return null;
        }
    }

    private static boolean validAuthority(URI uri) {
        return uri.getHost() != null && uri.getHost().equalsIgnoreCase(uri.getRawAuthority())
                && uri.getRawFragment() == null;
    }
}
