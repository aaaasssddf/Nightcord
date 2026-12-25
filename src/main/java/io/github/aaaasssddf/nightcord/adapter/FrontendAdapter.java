package io.github.aaaasssddf.nightcord.adapter;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.aaaasssddf.nightcord.dto.ErrorResponse;
import io.github.aaaasssddf.nightcord.service.SessionService;
import org.springframework.http.ResponseEntity;

import java.io.IOException;
import java.util.List;

/** 评论协议在 MVC 控制器之外需要的路由、错误和登录回调。未声明的路径不会自动放行。 */
public interface FrontendAdapter {
    String id();

    /** 公开读取包括 GET 和 HEAD，账号读取仅限 GET。写入均为 POST。 */
    default List<String> publicReads() { return List.of(); }
    default List<String> publicWrites() { return List.of(); }
    default List<String> accountReads() { return List.of(); }
    default List<String> accountWrites() { return List.of(); }

    /** 静态脚本、独立登录页等公开资源，沿用通用的 401 响应。 */
    default List<String> publicResources() { return List.of(); }

    /** 客户端跨域调用时随标准请求头一并放行的附加请求头。 */
    default List<String> extraHeaders() { return List.of(); }

    /** 仅列出 API 前缀以外明确使用无状态认证的写入路径。 */
    default List<String> csrfExemptions() { return List.of(); }

    /** 允许携带旧令牌加载的公开 GET 配置路径，禁止在此声明写入接口。 */
    default List<String> anonymousConfigReads() { return List.of(); }

    /** 需要明确使用 Bearer 而非 HTTP Basic 质询的额外路径。 */
    default List<String> bearerChallenges() { return List.of(); }

    default String expiredSession(boolean read) {
        return "{\"message\":\"Missing, invalid or expired session\"}";
    }

    default ResponseEntity<?> invalidRequest(String message) {
        return ResponseEntity.badRequest().body(new ErrorResponse(message));
    }

    /** origin 已在授权开始与回调时校验。对包含用户资料的内联脚本仍需安全序列化。 */
    default String loginCallback(SessionService.Login login, String origin, ObjectMapper json) throws IOException {
        return """
                if (window.opener) {
                    window.opener.postMessage({type:'nightcord:login',token:'%s'},'%s');
                    window.close();
                }
                """.formatted(login.token(), origin);
    }
}
