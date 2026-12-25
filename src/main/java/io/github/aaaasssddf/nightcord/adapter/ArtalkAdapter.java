package io.github.aaaasssddf.nightcord.adapter;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.aaaasssddf.nightcord.service.SessionService;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public final class ArtalkAdapter implements FrontendAdapter {
    @Override public String id() { return "artalk"; }

    @Override
    public List<String> publicReads() {
        return List.of("/api/v2/conf", "/api/v2/conf/auth/providers", "/api/v2/user/status",
                "/api/v2/comments", "/api/v2/stats/page_comment", "/api/v2/stats/page_pv",
                "/api/v2/comments/*", "/api/v2/user", "/api/v2/notifies");
    }

    @Override
    public List<String> publicResources() {
        return List.of("/artalk/nightcord-session.js", "/artalk/artalk-plugin-auth-0.0.4.js");
    }

    @Override public List<String> publicWrites() { return List.of("/api/v2/comments", "/api/v2/pages/pv"); }
    @Override public List<String> accountReads() { return List.of("/api/v2/auth/merge"); }
    @Override public List<String> accountWrites() { return List.of("/api/v2/user", "/api/v2/auth/logout"); }
    @Override public List<String> bearerChallenges() { return List.of("/api/v2/**"); }
    @Override public List<String> extraHeaders() { return List.of("X-Artalk-Guest"); }

    @Override
    public List<String> anonymousConfigReads() {
        // 插件初始化时可能携带过期令牌，必须能先获取配置才能清理旧会话。
        return List.of("/api/v2/conf", "/api/v2/conf/auth/providers");
    }

    @Override
    public String expiredSession(boolean read) {
        return """
                {"message":"登录已失效，请重新登录","nightcord_session_expired":true,"can_retry":%s}
                """.formatted(read);
    }

    @Override
    public String loginCallback(SessionService.Login login, String origin, ObjectMapper json) {
        // 官方插件会轮询弹窗，收到成功消息后由插件关闭窗口。
        return """
                const origin = '%2$s';
                function reply(event) {
                    if (!window.opener || event.source !== window.opener || event.origin !== origin
                        || event.data?.type !== 'ATK_LOGIN') return;
                    window.removeEventListener('message', reply);
                    window.opener.postMessage({type:'ATK_AUTH_CALLBACK',payload:'%1$s'}, origin);
                }
                window.addEventListener('message', reply);
                """.formatted(login.token(), origin);
    }
}
