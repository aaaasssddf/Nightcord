package io.github.aaaasssddf.nightcord.adapter;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.aaaasssddf.nightcord.service.SessionService;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@Component
public final class WalineAdapter implements FrontendAdapter {
    private static final List<String> APIS = List.of("/api/comment", "/api/article",
            "/waline/*/api/comment", "/waline/*/api/article");
    @Override public String id() { return "waline"; }

    @Override
    public List<String> publicResources() {
        return List.of("/waline/session.js", "/ui/login", "/waline/*/ui/login");
    }

    @Override public List<String> publicReads() { return APIS; }
    @Override public List<String> publicWrites() { return APIS; }
    @Override public List<String> csrfExemptions() { return List.of("/waline/*/api/comment", "/waline/*/api/article"); }

    @Override
    public String expiredSession(boolean read) {
        return "{\"errno\":401,\"errmsg\":\"登录已失效，请重新登录\"}";
    }

    @Override
    public ResponseEntity<?> invalidRequest(String message) {
        return ResponseEntity.badRequest().body(Map.of("errno", 400, "errmsg", message));
    }

    @Override
    public String loginCallback(SessionService.Login login, String origin, ObjectMapper json) throws IOException {
        var user = login.user();
        // Waline 的普通读者类型为 guest。评论作者和邮箱以服务端会话为准。
        var data = Map.of("token", login.token(), "objectId", user.id(), "display_name", user.nickname(),
                "email", "", "url", user.website() == null ? "" : user.website(), "type", "guest",
                "avatar", user.avatarUrl() == null ? "/artalk/icons/guest.svg" : user.avatarUrl());
        // 昵称等用户资料不可直接插入内联脚本，尤其要防止结束 script 标签。
        String payload = json.writeValueAsString(data).replace("<", "\\u003c");
        return """
                if (window.opener) {
                    const data = %s;
                    data.avatar = new URL('../../..' + data.avatar, location.href).href;
                    window.opener.postMessage({type:'userInfo', data}, '%s');
                }
                """.formatted(payload, origin);
    }
}
