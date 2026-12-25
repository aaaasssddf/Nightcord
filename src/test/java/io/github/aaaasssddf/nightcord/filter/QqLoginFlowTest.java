package io.github.aaaasssddf.nightcord.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.aaaasssddf.nightcord.service.AvatarDownloader;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "QQ_APP_ID=123456", "QQ_APP_KEY=qq-test-key",
        "GITHUB_CLIENT_ID=github-test", "GITHUB_CLIENT_SECRET=github-test-key"
})
@ActiveProfiles({"test", "qq", "github"})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class QqLoginFlowTest {
    private static final String ORIGIN = "https://blog.example";
    private static final String CALLBACK = "/login/oauth2/code/qq";
    private static final String OPEN_ID = "1234567890ABCDEF1234567890ABCDEF";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final AtomicBoolean followedRedirect = new AtomicBoolean();
    private static HttpServer server;

    @Autowired MockMvc mvc;
    @MockitoBean AvatarDownloader avatars;
    private static final String AVATAR = "q.qlogo.cn/qqapp/123456/" + OPEN_ID;

    @DynamicPropertySource
    static void qqEndpoints(DynamicPropertyRegistry properties) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", QqLoginFlowTest::reply);
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        String qq = "spring.security.oauth2.client.provider.qq.";
        properties.add(qq + "authorization-uri", () -> base + "/oauth2.0/authorize");
        properties.add(qq + "token-uri", () -> base + "/oauth2.0/token");
        properties.add(qq + "user-info-uri", () -> base + "/user/get_user_info");
    }

    @AfterAll
    static void stop() {
        if (server != null) server.stop(0);
    }

    // 授权码决定模拟结果。三个接口都只接受 QQ 文档规定的 GET 参数。
    private static void reply(HttpExchange exchange) throws IOException {
        try (exchange) {
            var uri = exchange.getRequestURI();
            var params = new HashMap<>(UriComponentsBuilder.fromUri(uri).build().getQueryParams().toSingleValueMap());
            params.replaceAll((key, value) -> URLDecoder.decode(value, StandardCharsets.UTF_8));
            String token = params.getOrDefault("access_token", "");
            if (!"GET".equals(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            Object body;
            switch (uri.getPath()) {
                case "/oauth2.0/token" -> {
                    if (!params.entrySet().containsAll(Map.of("grant_type", "authorization_code", "client_id", "123456",
                            "client_secret", "qq-test-key", "redirect_uri", "http://localhost" + CALLBACK,
                            "fmt", "json").entrySet())) {
                        exchange.sendResponseHeaders(400, -1);
                        return;
                    }
                    String code = params.get("code");
                    if ("redirect".equals(code)) {
                        exchange.getResponseHeaders().set("Location", "/never-follow");
                        exchange.sendResponseHeaders(302, -1);
                        return;
                    }
                    body = "token-error".equals(code) ? Map.of("error", 100020, "error_description", "upstream-error")
                            : Map.of("access_token", "upstream-" + code, "expires_in", 7200);
                }
                case "/oauth2.0/me" -> {
                    if (!"json".equals(params.get("fmt")) || !token.startsWith("upstream-")) {
                        exchange.sendResponseHeaders(400, -1);
                        return;
                    }
                    body = Map.of("client_id", token.equals("upstream-wrong-app") ? "654321" : "123456",
                            "openid", token.equals("upstream-empty-id") ? "" : OPEN_ID);
                }
                case "/user/get_user_info" -> {
                    boolean valid = "123456".equals(params.get("oauth_consumer_key")) && OPEN_ID.equals(params.get("openid"))
                            && token.startsWith("upstream-") && !token.equals("upstream-bad-profile");
                    body = Map.of("ret", valid ? 0 : 100030, "nickname", "昵称小叶",
                            "figureurl_qq_2", "http://" + AVATAR + "/100",
                            "figureurl_qq_1", "http://" + AVATAR + "/40");
                }
                default -> {
                    if ("/never-follow".equals(uri.getPath())) followedRedirect.set(true);
                    exchange.sendResponseHeaders(404, -1);
                    return;
                }
            }
            byte[] data = JSON.writeValueAsBytes(body);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, data.length);
            exchange.getResponseBody().write(data);
        }
    }

    private ResultActions callback(String code) throws Exception {
        var start = mvc.perform(get("/oauth2/authorization/qq").param("origin", ORIGIN).param("client", "artalk"))
                .andExpect(status().isFound()).andReturn();
        var uri = URI.create(start.getResponse().getRedirectedUrl());
        assertThat(uri.getHost()).isEqualTo("127.0.0.1");
        assertThat(uri.getPath()).isEqualTo("/oauth2.0/authorize");
        var query = UriComponentsBuilder.fromUri(uri).build().getQueryParams();
        assertThat(query.getFirst("scope")).isEqualTo("get_user_info");
        assertThat(query.getFirst("state")).isNotBlank();
        var session = (MockHttpSession) start.getRequest().getSession(false);
        return mvc.perform(get(CALLBACK).session(session).param("code", code)
                .param("state", URLDecoder.decode(query.getFirst("state"), StandardCharsets.UTF_8)));
    }

    private String login(String code) throws Exception {
        var html = callback(code).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(html).contains("ATK_AUTH_CALLBACK", ORIGIN).doesNotContain("upstream-", "qq-test-key", OPEN_ID);
        var matcher = Pattern.compile("payload:'([A-Za-z0-9_-]{43})'").matcher(html);
        assertThat(matcher.find()).isTrue();
        return "Bearer " + matcher.group(1);
    }

    @Test
    void qqAndGithubCoexistAndTheSameOpenIdKeepsItsCommentAuthor() throws Exception {
        mvc.perform(get("/api/v2/conf/auth/providers").header("Origin", ORIGIN))
                .andExpect(jsonPath("$.providers[1].name").value("qq"))
                .andExpect(jsonPath("$.providers[1].icon").value(containsString("qq-login.png")));
        mvc.perform(get("/artalk/icons/qq-login.png").header("Origin", ORIGIN))
                .andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith("image/png"));
        mvc.perform(get("/oauth2/authorization/github").param("origin", ORIGIN))
                .andExpect(status().isFound()).andExpect(header().string("Location", containsString("code_challenge_method=S256")));
        var picture = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(40, 40, BufferedImage.TYPE_INT_RGB), "png", picture);
        var large = URI.create("https://" + AVATAR + "/100");
        var small = URI.create("https://" + AVATAR + "/40");
        when(avatars.download(large)).thenThrow(new IOException("大头像不可用"));
        when(avatars.download(small)).thenReturn(picture.toByteArray());
        String auth = login("first");
        verify(avatars).download(large);
        verify(avatars).download(small);
        var profile = mvc.perform(get("/api/v2/user").header("Authorization", auth))
                .andExpect(jsonPath("$.user.name").value("昵称小叶"))
                .andExpect(jsonPath("$.user.auth_provider").value("qq"))
                .andExpect(jsonPath("$.user.avatar_url").value(containsString("/api/avatars/")))
                .andExpect(content().string(not(containsString("qlogo.cn"))))
                .andExpect(content().string(not(containsString(OPEN_ID)))).andReturn().getResponse();
        long id = JSON.readTree(profile.getContentAsByteArray()).at("/user/id").asLong();
        String avatar = JSON.readTree(profile.getContentAsByteArray()).at("/user/avatar_url").asText();
        assertThat(id).isPositive();
        mvc.perform(post("/api/v2/comments").header("Authorization", auth).contentType("application/json")
                        .content("{\"page_key\":\"qq\",\"content\":\"Hello\",\"auth_provider\":\"github\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user_id").value(id))
                .andExpect(jsonPath("$.avatar_url").value(avatar)).andExpect(content().string(not(containsString(OPEN_ID))))
                .andExpect(jsonPath("$.auth_provider").value("qq")).andExpect(jsonPath("$.nick").value("昵称小叶"));
        mvc.perform(get("/api/v2/user").header("Authorization", login("again")))
                .andExpect(jsonPath("$.user.id").value(id));
    }

    @ParameterizedTest
    @ValueSource(strings = {"token-error", "wrong-app", "empty-id", "bad-profile", "redirect"})
    void rejectsInvalidIdentityAndDoesNotFollowRedirects(String code) throws Exception {
        callback(code).andExpect(status().isUnauthorized())
                .andExpect(content().string(not(containsString("ATK_AUTH_CALLBACK"))));
        assertThat(followedRedirect).isFalse();
    }
}
