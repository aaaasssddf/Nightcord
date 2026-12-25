package io.github.aaaasssddf.nightcord.adapter;

import io.github.aaaasssddf.nightcord.entity.AuthBadge;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.List;
import java.util.Set;

@Component
public class QqPlatformAdapter implements LoginPlatformAdapter {
    private static final Set<String> HOSTS = Set.of("q.qlogo.cn", "thirdqq.qlogo.cn");

    @Override
    public AuthBadge badge() {
        return AuthBadge.QQ;
    }

    @Override
    public String loginIcon() {
        return "qq-login.png";
    }

    @Override
    public String actionLabel() {
        return "QQ登录";
    }

    @Override
    public List<String> avatarFields() {
        return List.of("figureurl_qq_2", "figureurl_qq_1");
    }

    @Override
    public URI trustedAvatar(URI candidate) {
        if (!HOSTS.contains(candidate.getHost())) return null;
        // 部分 QQ 头像仍返回 HTTP 地址，实际下载始终使用 HTTPS。
        return URI.create("https://" + candidate.getHost() + candidate.getRawPath()
                + (candidate.getRawQuery() == null ? "" : "?" + candidate.getRawQuery()));
    }
}
