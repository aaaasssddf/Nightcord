package io.github.aaaasssddf.nightcord.controller;

import io.github.aaaasssddf.nightcord.security.LoginProviders;
import io.github.aaaasssddf.nightcord.util.OpaqueTokens;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Waline 的登录窗口只列出本站已启用的第三方渠道。 */
@RestController
public class WalineAuthController {
    private final LoginProviders providers;
    private final String page;

    WalineAuthController(LoginProviders providers) throws IOException {
        this.providers = providers;
        this.page = new ClassPathResource("waline/login.html").getContentAsString(StandardCharsets.UTF_8);
    }

    @GetMapping(value = {"/ui/login", "/waline/{site}/ui/login"}, produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> login(@RequestHeader(value = HttpHeaders.REFERER, required = false) String referer,
                                        @RequestParam(required = false) String origin) {
        // 原版桌面客户端不会传 origin，只从浏览器提供的来源提取协议、域名和端口。
        if (origin == null && referer != null) origin = referrerOrigin(referer);
        if (origin != null && !providers.allowsOrigin(origin)) return ResponseEntity.status(403).build();

        String nonce = OpaqueTokens.generate();
        var buttons = new StringBuilder();
        for (var option : providers.options()) {
            String icon = switch (option.id()) {
                case "github", "google" -> option.id() + ".svg";
                case "qq" -> "qq-login.png";
                default -> "OIDC".equals(option.protocol()) ? "oidc.svg" : "oauth2.svg";
            };
            String label = "qq".equals(option.id()) ? "QQ" : option.name();
            String href = origin == null ? "#" : option.loginUrl() + "?client=waline&origin="
                    + URLEncoder.encode(origin, StandardCharsets.UTF_8);
            buttons.append("""
                    <a data-provider="%s" href="%s"><img src="/artalk/icons/%s" alt="">%s</a>
                    """.formatted(option.id(), HtmlUtils.htmlEscape(href), icon, HtmlUtils.htmlEscape(label)));
        }
        if (buttons.isEmpty()) buttons.append("<p>暂未开放社交登录，可直接使用游客评论。</p>");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header("Referrer-Policy", "no-referrer")
                .header("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'; img-src 'self'; "
                        + "style-src 'nonce-" + nonce + "'; script-src 'nonce-" + nonce + "'")
                .body(page.replace("{{nonce}}", nonce).replace("{{buttons}}", buttons));
    }

    private String referrerOrigin(String referrer) {
        try {
            var url = URI.create(referrer);
            if (url.getHost() != null && url.getRawUserInfo() == null) {
                return url.getScheme() + "://" + url.getRawAuthority();
            }
        } catch (IllegalArgumentException invalid) {
            // 非法来源不能用于构造登录链接。
        }
        return "";
    }
}
