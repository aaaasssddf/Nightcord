package io.github.aaaasssddf.nightcord.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.aaaasssddf.nightcord.entity.AttachmentType;
import io.github.aaaasssddf.nightcord.service.AttachmentService;
import io.github.aaaasssddf.nightcord.storage.LocalAttachmentStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"nightcord.storage.max-bytes=80000", "nightcord.storage.max-per-comment=2"})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class AttachmentTest {
    @TempDir static Path root;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AttachmentService attachments;
    @MockitoSpyBean LocalAttachmentStorage storage;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager manager;

    @DynamicPropertySource
    static void storageRoot(DynamicPropertyRegistry registry) {
        registry.add("nightcord.storage.root", root::toString);
    }

    private static final String UPLOAD = "/api/comments/{id}/attachments";
    private static final String ADMIN = "/api/admin/comments/{id}";

    private JsonNode read(ResultActions response) throws Exception {
        return json.readTree(response.andReturn().getResponse().getContentAsByteArray());
    }

    private record Draft(String id, String token) {}

    private Draft create(String page, String parent) throws Exception {
        var result = read(mvc.perform(post("/api/sites/Twilight/pages/{page}/comments", page)
                .contentType("application/json").content("""
                        {"nickname":"Ann","content":"test","parentId":"%s"}
                        """.formatted(parent))).andExpect(status().isCreated()));
        return new Draft(result.get("id").asText(), result.get("uploadToken").asText());
    }

    private ResultActions upload(Draft draft, MockMultipartFile file) throws Exception {
        return mvc.perform(multipart(UPLOAD, draft.id()).file(file).header("X-Upload-Token", draft.token()));
    }

    private static MockMultipartFile picture() throws IOException {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", bytes);
        return new MockMultipartFile("file", "图像.png", "application/octet-stream", bytes.toByteArray());
    }

    private void approve(String id) throws Exception {
        mvc.perform(patch(ADMIN + "/approve", id).with(user("reviewer").roles("ADMIN")))
                .andExpect(status().isOk());
    }

    @Test
    void tokenIsBoundToOnePendingCommentAndPublicAccessTracksModeration() throws Exception {
        var comment = create("photo", "");
        var other = create("another", "");
        var file = picture();
        mvc.perform(multipart(UPLOAD, comment.id()).file(file)).andExpect(status().isForbidden());
        upload(new Draft(comment.id(), other.token()), file).andExpect(status().isForbidden());
        JsonNode info = read(upload(comment, file).andExpect(status().isCreated())
                .andExpect(jsonPath("$.mediaType").value("image/png")));
        String url = info.get("url").asText();
        var path = root.resolve(info.get("id").asText());
        assertThat(path).hasBinaryContent(file.getBytes());
        mvc.perform(get(url)).andExpect(status().isNotFound());
        String preview = "/api/admin/attachments/" + info.get("id").asText();
        mvc.perform(get(preview)).andExpect(status().isUnauthorized());
        mvc.perform(get(preview).with(user("reviewer").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(content().bytes(file.getBytes()));
        mvc.perform(get(url).with(user("reviewer").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(content().bytes(file.getBytes()));
        mvc.perform(get("/api/admin/comments?articleId=photo&siteKey=Twilight")
                        .with(user("reviewer").roles("ADMIN")))
                .andExpect(jsonPath("$[0].attachments[0].url").value(url))
                .andExpect(jsonPath("$[0].uploadToken").doesNotExist());
        mvc.perform(patch(ADMIN + "/approve?expectedVersion=0", comment.id())
                .with(user("reviewer").roles("ADMIN"))).andExpect(status().is4xxClientError());
        approve(comment.id());
        upload(comment, file).andExpect(status().isForbidden());
        mvc.perform(get("/api/sites/Twilight/pages/photo/comments"))
                .andExpect(jsonPath("$[0].attachments[0].url").value(url))
                .andExpect(jsonPath("$[0].uploadToken").doesNotExist());
        mvc.perform(get("/api/v2/comments?page_key=photo"))
                .andExpect(jsonPath("$.comments[0].content", containsString(url)));
        mvc.perform(get("/api/comment?path=photo"))
                .andExpect(jsonPath("$.data.data[0].comment", containsString(url)));
        mvc.perform(post("/api/twikoo").contentType("application/json")
                        .content("{\"event\":\"COMMENT_GET\",\"url\":\"photo\"}"))
                .andExpect(jsonPath("$.data[0].comment", containsString(url)));
        mvc.perform(head(url)).andExpect(status().isOk());
        mvc.perform(get(url)).andExpect(status().isOk()).andExpect(content().contentType("image/png"))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().bytes(file.getBytes()));
        mvc.perform(get(url).header("Range", "bytes=0-7")).andExpect(status().isPartialContent())
                .andExpect(content().bytes(Arrays.copyOf(file.getBytes(), 8)));
        String deleteUrl = "/api/admin/attachments/" + info.get("id").asText();
        mvc.perform(delete(deleteUrl)).andExpect(status().isUnauthorized());
        mvc.perform(delete(deleteUrl).with(user("reviewer").roles("ADMIN"))).andExpect(status().isNoContent());
        mvc.perform(get(url)).andExpect(status().isNotFound());
        assertThat(path).doesNotExist();
    }

    @Test
    void uploadTokensExpireAndCannotBeReusedAfterRestoringAComment() throws Exception {
        var expired = create("expired", "");
        jdbc.update("UPDATE comments SET created_at = ? WHERE id = ?",
                System.currentTimeMillis() - 31 * 60_000L, expired.id());
        upload(expired, picture()).andExpect(status().isForbidden());

        var restored = create("restored", "");
        var stored = jdbc.queryForObject("SELECT upload_token_hash FROM comments WHERE id = ?",
                String.class, restored.id());
        assertThat(stored).isNotBlank().isNotEqualTo(restored.token());
        for (var action : List.of("reject", "restore")) {
            mvc.perform(patch(ADMIN + "/" + action, restored.id()).with(user("reviewer").roles("ADMIN")))
                    .andExpect(status().isOk());
        }
        upload(restored, picture()).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT upload_token_hash FROM comments WHERE id = ?",
                String.class, restored.id())).isNull();
    }

    @Test
    void administratorCanUploadButHiddenParentsBlockPublicDownloads() throws Exception {
        var parent = create("discussion", "");
        approve(parent.id());
        var child = create("discussion", parent.id());
        approve(child.id());
        var info = read(mvc.perform(multipart(UPLOAD, child.id()).file(picture())
                .with(user("reviewer").roles("ADMIN"))).andExpect(status().isCreated()));
        var url = info.get("url").asText();
        mvc.perform(get(url)).andExpect(status().isOk());
        mvc.perform(delete(ADMIN, parent.id()).with(user("reviewer").roles("ADMIN")))
                .andExpect(status().isOk());
        mvc.perform(get(url)).andExpect(status().isNotFound());
    }

    @Test
    void rejectsUnsafeFilesAndLimitsEachComment() throws Exception {
        var comment = create("validation", "");
        for (String body : List.of("<svg onload='bad()'></svg>", "<html>unknown</html>", "%PDF-1.7\n1 0 obj\nendobj\n%%EOF")) {
            upload(comment, new MockMultipartFile("file", "photo.png", "image/png", body.getBytes()))
                    .andExpect(status().isUnsupportedMediaType());
        }
        upload(comment, new MockMultipartFile("file", "../photo.png", "image/png", picture().getBytes()))
                .andExpect(status().isBadRequest());
        upload(comment, new MockMultipartFile("file", "large.png", "image/png", new byte[80001]))
                .andExpect(status().isPayloadTooLarge());
        upload(comment, new MockMultipartFile("file", "empty.png", "image/png", new byte[0]))
                .andExpect(status().isBadRequest());
        assertThat(attachments.metadata(List.of(comment.id()))).isEmpty();
        upload(comment, picture()).andExpect(status().isCreated());
        upload(comment, picture()).andExpect(status().isCreated());
        upload(comment, picture()).andExpect(status().isConflict());
        assertThat(attachments.metadata(List.of(comment.id())).get(comment.id())).hasSize(2);
    }

    private static byte[] wave() {
        return ByteBuffer.allocate(70044).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".getBytes()).putInt(70036).put("WAVEfmt ".getBytes()).putInt(16)
                .putShort((short) 1).putShort((short) 1).putInt(8000).putInt(8000)
                .putShort((short) 1).putShort((short) 8).put("data".getBytes()).putInt(70000).array();
    }

    private static byte[] mp4() {
        return ByteBuffer.allocate(40).putInt(24).put("ftypisom".getBytes()).putInt(512)
                .put("isommp42".getBytes()).putInt(8).put("moov".getBytes()).putInt(8).put("mdat".getBytes()).array();
    }

    @Test
    void detectsWaveAndMp4HeadersWithoutTrustingDeclaredType() throws Exception {
        var comment = create("media", "");
        upload(comment, new MockMultipartFile("file", "audio.wav", "image/jpeg", wave()))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.mediaType").value("audio/wav"));
        upload(comment, new MockMultipartFile("file", "video.mp4", "application/octet-stream", mp4()))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.mediaType").value("video/mp4"));
    }

    @ParameterizedTest
    @EnumSource(value = AttachmentType.class, names = {"IMAGE", "AUDIO", "VIDEO"})
    void checksDetectedTypeBeforeWritingToStorage(AttachmentType allowed) throws Exception {
        doReturn(Set.of(allowed)).when(storage).supportedTypes();
        var comment = create("storage-" + allowed, "");
        var samples = Map.of(AttachmentType.IMAGE, picture().getBytes(),
                AttachmentType.AUDIO, wave(), AttachmentType.VIDEO, mp4());

        for (var sample : samples.entrySet()) {
            if (sample.getKey() == allowed) continue;
            upload(comment, new MockMultipartFile("file", "photo.png", "image/png", sample.getValue()))
                    .andExpect(status().isUnsupportedMediaType());
        }
        verify(storage, never()).save(any(), any(), anyLong());
        assertThat(attachments.metadata(List.of(comment.id()))).isEmpty();
        assertThat(jdbc.queryForObject("SELECT version FROM comments WHERE id = ?", Long.class, comment.id())).isZero();

        upload(comment, new MockMultipartFile("file", "media.bin", "application/octet-stream", samples.get(allowed)))
                .andExpect(status().isCreated());
    }

    @Test
    void emptyCapabilitiesStopNewUploadsButPreserveExistingDownloadsAndDeletion() throws Exception {
        var comment = create("existing-attachment", "");
        var file = picture();
        var info = read(upload(comment, file).andExpect(status().isCreated()));
        doReturn(Set.of()).when(storage).supportedTypes();

        upload(comment, file).andExpect(status().isUnsupportedMediaType());
        approve(comment.id());
        mvc.perform(get(info.get("url").asText())).andExpect(status().isOk())
                .andExpect(content().bytes(file.getBytes()));
        mvc.perform(delete("/api/admin/attachments/{id}", info.get("id").asText())
                .with(user("reviewer").roles("ADMIN"))).andExpect(status().isNoContent());
        assertThat(attachments.metadata(List.of(comment.id()))).isEmpty();
    }

    @Test
    void storageAndMetadataRollBackTogether() throws Exception {
        var comment = create("rollback", "");
        var tx = new TransactionTemplate(manager);
        var info = tx.execute(status -> {
            var saved = assertDoesNotThrow(() -> attachments.upload(comment.id(), picture(), comment.token(), false));
            assertThat(root.resolve(saved.id())).exists();
            status.setRollbackOnly();
            return saved;
        });
        assertThat(root.resolve(info.id())).doesNotExist();
        assertThat(attachments.metadata(List.of(comment.id()))).isEmpty();
        var saved = attachments.upload(comment.id(), picture(), comment.token(), false);
        tx.executeWithoutResult(status -> {
            attachments.delete(UUID.fromString(saved.id()));
            status.setRollbackOnly();
        });
        assertThat(root.resolve(saved.id())).exists();
        assertThat(attachments.metadata(List.of(comment.id())).get(comment.id())).containsExactly(saved);
    }

    @Test
    void localStorageNeverOverwritesAndRemovesPartialWrites() throws Exception {
        var storage = new LocalAttachmentStorage(root.toString());
        var id = UUID.randomUUID();
        byte[] data = {1, 2, 3};
        assertThatThrownBy(() -> storage.save(id, new ByteArrayInputStream(data), 4))
                .isInstanceOf(IOException.class);
        assertThat(root.resolve(id.toString())).doesNotExist();
        storage.save(id, new ByteArrayInputStream(data), 3);
        assertThatThrownBy(() -> storage.save(id, new ByteArrayInputStream(data), 3))
                .isInstanceOf(FileAlreadyExistsException.class);
        assertThat(root.resolve(id.toString())).hasBinaryContent(data);
    }
}
