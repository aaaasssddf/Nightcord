package io.github.aaaasssddf.nightcord.util;

import io.github.aaaasssddf.nightcord.entity.AuthBadge;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 头像只能来自登录平台的资料，评论客户端只能看到本站的随机图片地址。 */
public final class AvatarUrls {
    private static final Set<String> QQ_HOSTS = Set.of("q.qlogo.cn", "thirdqq.qlogo.cn");

    private AvatarUrls() {}

    public static String path(String key) {
        return key == null ? null : "/api/avatars/" + key;
    }

    public static List<URI> sources(AuthBadge provider, Map<String, Object> attributes) {
        List<String> fields = switch (provider) {
            case GITHUB -> List.of("avatar_url");
            case QQ -> List.of("figureurl_qq_2", "figureurl_qq_1");
            default -> List.of();
        };
        return fields.stream().map(field -> trusted(provider, attributes.get(field)))
                .filter(Objects::nonNull).distinct().toList();
    }

    private static URI trusted(AuthBadge provider, Object value) {
        if (!(value instanceof String url) || url.isBlank() || url.length() > 2048) return null;
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            if (host == null || !host.equalsIgnoreCase(uri.getRawAuthority()) || uri.getFragment() != null) return null;
            boolean secure = "https".equalsIgnoreCase(uri.getScheme());
            if (provider == AuthBadge.GITHUB && secure && host.matches("avatars[0-3]?\\.githubusercontent\\.com")
                    && uri.getRawPath().matches("/u/[0-9]+")) {
                // 仅取小图，避免下载原始大图或转发其他查询参数。
                return URI.create("https://avatars.githubusercontent.com" + uri.getRawPath() + "?s=128");
            }
            if (provider == AuthBadge.QQ && QQ_HOSTS.contains(host)
                    && (secure || "http".equalsIgnoreCase(uri.getScheme()))) {
                // QQ 的部分资料仍给出 HTTP 地址，下载时只使用 HTTPS。
                return URI.create("https://" + host + uri.getRawPath()
                        + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery()));
            }
        } catch (IllegalArgumentException invalid) {
            // 无效地址不影响登录或下一个候选头像。
        }
        return null;
    }
}
