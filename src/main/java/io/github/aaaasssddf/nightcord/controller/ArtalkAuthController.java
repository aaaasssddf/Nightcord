package io.github.aaaasssddf.nightcord.controller;

import io.github.aaaasssddf.nightcord.entity.Account;
import io.github.aaaasssddf.nightcord.entity.AuthBadge;
import io.github.aaaasssddf.nightcord.security.LoginProviders;
import io.github.aaaasssddf.nightcord.service.AccountService;
import io.github.aaaasssddf.nightcord.service.SessionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 将 Artalk 官方登录插件的请求转换为 Nightcord 的认证和用户资料操作。 */
@RestController
@RequestMapping("/api/v2")
public class ArtalkAuthController {
    private static final String AUTH_PLUGIN = "/artalk/artalk-plugin-auth-0.0.4.js";
    private static final String SESSION_PLUGIN = "/artalk/nightcord-session.js";
    private final LoginProviders providers;
    private final AccountService accounts;
    private final SessionService sessions;
    private final FrontendSupport frontendSupport;

    ArtalkAuthController(LoginProviders providers, AccountService accounts, SessionService sessions,
                         FrontendSupport frontendSupport) {
        this.providers = providers;
        this.accounts = accounts;
        this.sessions = sessions;
        this.frontendSupport = frontendSupport;
    }

    /** 跨域请求使用浏览器发送的 Origin，同源 GET 可能没有该请求头。 */
    private String loginOrigin(HttpServletRequest request) {
        if (providers.options().isEmpty()) return null;
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        if (origin == null) {
            origin = ServletUriComponentsBuilder.fromRequestUri(request).replacePath(null).build().toUriString();
        }
        return providers.allowsOrigin(origin) ? origin : null;
    }

    @GetMapping("/conf")
    public Map<String, Object> config(HttpServletRequest request) {
        var frontend = new LinkedHashMap<String, Object>();
        for (String feature : List.of("vote", "imgUpload", "versionCheck", "uaBadge", "emoticons", "listSort")) {
            frontend.put(feature, false);
        }
        // 即使暂时停用登录渠道，历史评论仍需展示作者的认证方式。
        frontend.put("pluginURLs", loginOrigin(request) == null
                ? List.of(SESSION_PLUGIN) : List.of(AUTH_PLUGIN, SESSION_PLUGIN));
        return Map.of("version", Map.of("app", "Nightcord", "version", "2.11.0", "commit_hash", ""),
                "frontend_conf", frontend);
    }

    public record Method(String name, String label, String icon, String path) {}

    @GetMapping("/conf/auth/providers")
    public Map<String, Object> methods(HttpServletRequest request) {
        var methods = new ArrayList<Method>();
        String origin = loginOrigin(request);
        if (origin != null) {
            String icons = frontendSupport.publicBase() + "/artalk/icons/";
            String query = "?client=artalk&origin=" + URLEncoder.encode(origin, StandardCharsets.UTF_8);
            for (var option : providers.options()) {
                // email 和 skip 会触发插件内置的密码登录和游客流程。
                String id = option.id();
                String name = "skip".equals(id) || "email".equals(id) ? "external:" + id : id;
                AuthBadge badge = switch (id) {
                    case "github" -> AuthBadge.GITHUB;
                    case "google" -> AuthBadge.GOOGLE;
                    case "qq" -> AuthBadge.QQ;
                    default -> "OIDC".equals(option.protocol()) ? AuthBadge.OIDC : AuthBadge.OAUTH2;
                };
                // QQ 登录按钮使用腾讯官方小图标，评论作者的单色认证标识另行展示。
                String icon = badge == AuthBadge.QQ ? "qq-login.png" : badge.code() + ".svg";
                String label = badge == AuthBadge.QQ ? "QQ登录" : option.name();
                methods.add(new Method(name, label, icons + icon, option.loginUrl() + query));
            }
            methods.add(new Method("skip", "游客评论", icons + "guest.svg", ""));
        }
        // 插件以登录地址的来源校验回调，二者均由同一后端提供。
        return Map.of("anonymous", true, "providers", methods);
    }

    @GetMapping("/user")
    public Map<String, ?> user(@AuthenticationPrincipal Account account) {
        if (account == null) return Map.of("is_login", false, "notifies_count", 0, "notifies", List.of());
        return Map.of("is_login", true, "notifies_count", 0, "notifies", List.of(), "user", profile(account));
    }

    @GetMapping("/user/status")
    public Map<String, Object> status(@AuthenticationPrincipal Account account) {
        return Map.of("is_login", account != null, "is_admin", account != null && "ADMIN".equals(account.role()),
                "auth_provider", account == null ? AuthBadge.GUEST : account.authProvider(),
                "avatar_url", avatar(account));
    }

    private String avatar(Account user) {
        return user == null || user.avatarKey() == null ? "" : frontendSupport.avatar(user.avatarKey());
    }

    private Map<String, Object> profile(Account user) {
        return Map.of("id", user.id(), "name", user.nickname(), "email", user.email() == null ? "" : user.email(),
                "link", user.website() == null ? "" : user.website(), "is_admin", "ADMIN".equals(user.role()),
                "badge_name", "", "badge_color", "", "receive_email", false, "auth_provider", user.authProvider(),
                "avatar_url", avatar(user));
    }

    public record Profile(@NotBlank @Size(max = 100) String name, @Size(max = 2048) String link,
                          @Size(max = 254) String email) {}

    @PostMapping("/user")
    public Map<String, ?> update(@AuthenticationPrincipal Account account, @Valid @RequestBody Profile body) {
        if (body.email() != null && !body.email().equals(account.email() == null ? "" : account.email())) {
            throw new IllegalArgumentException("请在第三方登录平台管理邮箱");
        }
        return Map.of("user", profile(accounts.updateProfile(account.id(), body.name(), body.link())));
    }

    @GetMapping("/auth/merge")
    public Map<String, ?> mergeCheck() {
        // 插件登录后自动检查历史账号。Nightcord 不根据邮箱或昵称合并作者。
        return Map.of("need_merge", false, "user_names", List.of());
    }

    @PostMapping("/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@RequestHeader(HttpHeaders.AUTHORIZATION) String authorization) {
        sessions.logout(authorization.substring("Bearer".length()).strip());
    }
}
