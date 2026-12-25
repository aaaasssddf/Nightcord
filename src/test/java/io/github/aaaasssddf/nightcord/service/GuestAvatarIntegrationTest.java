package io.github.aaaasssddf.nightcord.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.aaaasssddf.nightcord.repository.CommentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Transactional
class GuestAvatarIntegrationTest {
    private static final String ARTALK = "/api/v2/comments";
    private static final String NATIVE = "/api/sites/Twilight/pages/guest-avatars/comments";
    private static final String ADMIN = "/api/admin/comments";
    private static final String EMAIL = "visitor@example.org";

    @MockitoBean AvatarDownloader downloader;
    @Autowired AuthService auth;
    @Autowired CommentRepository comments;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    private static byte[] image(String format, int width) throws IOException {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, 160, BufferedImage.TYPE_INT_RGB), format, bytes);
        return bytes.toByteArray();
    }

    private static String data(String format, byte[] bytes) {
        return "data:image/" + format + ";base64," + Base64.getEncoder().encodeToString(bytes);
    }

    private ResultActions submit(String avatar) throws Exception {
        return mvc.perform(post(ARTALK).contentType("application/json").content(json.writeValueAsBytes(Map.of(
                "page_key", "guest-avatars", "name", "Guest", "email", EMAIL, "content", "Hello",
                "guest_avatar", avatar))));
    }

    private void moderate(String id, String action) throws Exception {
        mvc.perform(patch(ADMIN + "/{id}/{action}", id, action).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk());
    }

    @Test
    void onlyModeratorsCanPreviewPendingAvatarsAndRejectionHidesThemAgain() throws Exception {
        var response = submit(data("jpeg", image("jpeg", 300))).andExpect(status().isOk())
                .andExpect(jsonPath("$.auth_provider").value("guest"))
                .andExpect(jsonPath("$.guest_avatar").doesNotExist()).andReturn().getResponse();
        var body = json.readTree(response.getContentAsByteArray());
        String id = comments.resolveNumber(body.get("id").asLong()).orElseThrow();
        String path = "/api/avatars/" + id;
        String preview = ADMIN + "/" + id + "/avatar";
        assertThat(body.path("avatar_url").asText()).isEqualTo("http://localhost" + path);
        mvc.perform(get(path)).andExpect(status().isNotFound());
        mvc.perform(get(preview)).andExpect(status().isUnauthorized());
        mvc.perform(get(preview).with(user("reader"))).andExpect(status().isForbidden());
        mvc.perform(get(ADMIN).with(user("admin").roles("ADMIN"))).andExpect(jsonPath("$[0].avatarUrl").value(path));
        byte[] png = mvc.perform(get(preview).with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andExpect(content().contentType("image/png")).andReturn().getResponse().getContentAsByteArray();
        var thumbnail = ImageIO.read(new ByteArrayInputStream(png));
        assertThat(thumbnail.getWidth()).isEqualTo(128);
        assertThat(thumbnail.getHeight()).isEqualTo(128);

        moderate(id, "approve");
        mvc.perform(get(path)).andExpect(status().isOk()).andExpect(content().contentType("image/png"))
                .andExpect(header().string("Cache-Control", "no-store")).andExpect(content().bytes(png));
        mvc.perform(get(NATIVE)).andExpect(jsonPath("$[0].avatarUrl").value(path));
        mvc.perform(get(ARTALK + "?page_key=guest-avatars"))
                .andExpect(jsonPath("$.comments[0].avatar_url").value("http://localhost" + path));
        moderate(id, "reject");
        mvc.perform(get(path)).andExpect(status().isNotFound());
        verifyNoInteractions(downloader);
    }

    @Test
    void replyAvatarFollowsThreadVisibilityAndDoesNotChangeSameEmailParent() throws Exception {
        var root = mvc.perform(post(NATIVE).contentType("application/json").content(json.writeValueAsBytes(Map.of(
                        "nickname", "Guest", "email", EMAIL, "content", "Root"))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.avatarUrl").doesNotExist())
                .andReturn().getResponse();
        String parent = json.readTree(root.getContentAsByteArray()).get("id").asText();
        moderate(parent, "approve");
        var reply = mvc.perform(post(NATIVE).contentType("application/json").content(json.writeValueAsBytes(Map.of(
                        "nickname", "Guest", "email", EMAIL, "content", "Reply", "parentId", parent,
                        "guestAvatar", data("png", image("png", 160)))))).andExpect(status().isCreated())
                .andReturn().getResponse();
        var body = json.readTree(reply.getContentAsByteArray());
        String id = body.get("id").asText();
        String path = "/api/avatars/" + id;
        assertThat(body.path("avatarUrl").asText()).isEqualTo(path);
        moderate(id, "approve");
        mvc.perform(get(ARTALK + "/{number}", comments.findView(id).publicId()))
                .andExpect(jsonPath("$.comment.avatar_url").value("http://localhost" + path))
                .andExpect(jsonPath("$.reply_comment.avatar_url").doesNotExist());
        mvc.perform(get(path)).andExpect(status().isOk());
        moderate(parent, "spam");
        mvc.perform(get(path)).andExpect(status().isNotFound());
    }

    @Test
    void malformedMislabeledOrOversizedImagesLeaveNoCommentsOrAvatars() throws Exception {
        byte[] png = image("png", 160);
        // 在合法 PNG 后补齐字节，确保大小限制独立于图片解码器是否接受尾随数据。
        for (String invalid : List.of("https://example.org/test.png", "data:image/png;base64,***",
                "data:image/png;base64,AQID", data("jpeg", png), data("png", image("png", 513)),
                data("png", Arrays.copyOf(png, 96 * 1024 + 1)))) {
            submit(invalid).andExpect(status().isBadRequest());
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM comments", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM guest_avatars", Integer.class)).isZero();
        verifyNoInteractions(downloader);
    }

    @Test
    void signedInCommentKeepsTheProviderAvatar() throws Exception {
        when(downloader.download(any(URI.class))).thenReturn(image("png", 160));
        var principal = new DefaultOAuth2User(List.of(), Map.of("id", 123, "name", "Alice",
                "avatar_url", "https://avatars.githubusercontent.com/u/123"), "id");
        var login = auth.login(new OAuth2AuthenticationToken(principal, List.of(), "github"));
        String key = login.user().avatarKey();
        assertThat(key).isNotBlank();
        mvc.perform(post(ARTALK).header("Authorization", "Bearer " + login.token()).contentType("application/json")
                        .content(json.writeValueAsBytes(Map.of("page_key", "guest-avatars", "content", "Member",
                                "guest_avatar", data("png", image("png", 200))))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.auth_provider").value("github"))
                .andExpect(jsonPath("$.avatar_url").value("http://localhost/api/avatars/" + key));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM guest_avatars", Integer.class)).isZero();
    }
}
