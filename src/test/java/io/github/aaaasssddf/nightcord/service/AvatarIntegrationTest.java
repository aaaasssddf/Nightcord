package io.github.aaaasssddf.nightcord.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Transactional
class AvatarIntegrationTest {
    private static final String COMMENTS = "/api/sites/Twilight/pages/avatars/comments";
    private static final String SOURCE = "https://avatars.githubusercontent.com/u/123?v=4";
    private static final int RED = 0xffff0000;
    private static final int BLUE = 0xff0000ff;

    @MockitoBean AvatarDownloader downloader;
    @Autowired AuthService auth;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private String login(String source) {
        var principal = new DefaultOAuth2User(List.of(), Map.of("id", 123, "name", "Alice",
                "avatar_url", source, "access_token", "upstream-test-token"), "id");
        return auth.login(new OAuth2AuthenticationToken(principal, List.of(), "github")).token();
    }

    private static byte[] png(int color) throws IOException {
        var image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, color);
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return bytes.toByteArray();
    }

    private static ResultMatcher privateFieldsHidden(String token) {
        return result -> assertThat(result.getResponse().getContentAsString()).doesNotContain(
                "avatars.githubusercontent.com", "upstream-test-token", "forged.example", token);
    }

    private String avatar(String token) throws Exception {
        var body = mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(privateFieldsHidden(token))
                .andExpect(jsonPath("$.avatarKey").doesNotExist()).andReturn().getResponse();
        String path = json.readTree(body.getContentAsByteArray()).path("avatarUrl").asText();
        assertThat(path).matches("/api/avatars/[a-f0-9-]{36}");
        return path;
    }

    private void assertImage(String path, int color) throws Exception {
        byte[] data = mvc.perform(get(path)).andExpect(status().isOk())
                .andExpect(content().contentType("image/png")).andReturn().getResponse().getContentAsByteArray();
        assertThat(ImageIO.read(new ByteArrayInputStream(data)).getRGB(0, 0)).isEqualTo(color);
    }

    @Test
    void githubAvatarIsSharedByTheProfileAndCommentsAndCannotBeOverridden() throws Exception {
        when(downloader.download(any(URI.class))).thenReturn(png(RED));
        String token = login(SOURCE);
        String bearer = "Bearer " + token;
        String path = avatar(token);
        String url = "http://localhost" + path;
        assertImage(path, RED);
        mvc.perform(get("/api/v2/user").header("Authorization", bearer))
                .andExpect(jsonPath("$.user.avatar_url").value(url)).andExpect(privateFieldsHidden(token));
        mvc.perform(get("/api/v2/user/status").header("Authorization", bearer))
                .andExpect(jsonPath("$.avatar_url").value(url)).andExpect(privateFieldsHidden(token));
        mvc.perform(post("/api/v2/comments").header("Authorization", bearer).contentType("application/json")
                        .content("""
                                {"page_key":"avatars","content":"Artalk","avatar_url":"https://forged.example/a"}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.avatar_url").value(url))
                .andExpect(privateFieldsHidden(token));
        var comment = mvc.perform(post(COMMENTS).header("Authorization", bearer).contentType("application/json")
                        .content("""
                                {"content":"Native","avatarUrl":"https://forged.example/b"}
                                """))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.avatarUrl").value(path))
                .andExpect(privateFieldsHidden(token)).andReturn().getResponse();
        String id = json.readTree(comment.getContentAsByteArray()).path("id").asText();
        mvc.perform(patch("/api/admin/comments/{id}/approve", id).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk());
        mvc.perform(get(COMMENTS)).andExpect(jsonPath("$[0].avatarUrl").value(path))
                .andExpect(privateFieldsHidden(token));
        mvc.perform(get("/api/v2/comments?page_key=avatars")).andExpect(jsonPath("$.comments[0].avatar_url").value(url))
                .andExpect(privateFieldsHidden(token));
        mvc.perform(get("/api/comment?path=avatars")).andExpect(jsonPath("$.data.data[0].avatar").value(url));
        mvc.perform(post("/api/twikoo").contentType("application/json").content("""
                {"event":"COMMENT_GET","url":"avatars"}
                """)).andExpect(jsonPath("$.data[0].avatar").value(url));
        verify(downloader).download(any(URI.class));
    }

    @Test
    void loginRefreshesChangedImagesAndKeepsTheLastGoodCopyOnFailure() throws Exception {
        when(downloader.download(any(URI.class))).thenReturn(png(RED), png(RED), png(BLUE))
                .thenThrow(new IOException("头像服务暂不可用")).thenReturn(new byte[]{1, 2, 3});
        String token = login(SOURCE);
        String first = avatar(token);
        var submitted = mvc.perform(post(COMMENTS).header("Authorization", "Bearer " + token)
                        .contentType("application/json").content("{\"content\":\"First avatar\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse();
        String comment = json.readTree(submitted.getContentAsByteArray()).path("id").asText();
        mvc.perform(patch("/api/admin/comments/{id}/approve", comment).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk());
        assertThat(avatar(login(SOURCE))).isEqualTo(first);
        String second = avatar(login(SOURCE));
        assertThat(second).isNotEqualTo(first);
        assertThat(avatar(login(SOURCE))).isEqualTo(second);
        assertThat(avatar(login(SOURCE))).isEqualTo(second);
        assertImage(second, BLUE);
        mvc.perform(get(COMMENTS)).andExpect(jsonPath("$[0].avatarUrl").value(second));
        mvc.perform(get("/api/v2/comments?page_key=avatars"))
                .andExpect(jsonPath("$.comments[0].avatar_url").value("http://localhost" + second));
        mvc.perform(get(first)).andExpect(status().isNotFound());
    }

    @Test
    void unknownHostIsNeverContactedAndDoesNotPreventLogin() throws Exception {
        String token = login("https://avatars.githubusercontent.com.forged.example/u/123");
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.avatarUrl").doesNotExist())
                .andExpect(privateFieldsHidden(token));
        verifyNoInteractions(downloader);
    }
}
