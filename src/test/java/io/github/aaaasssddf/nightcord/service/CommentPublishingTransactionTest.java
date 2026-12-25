package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.dto.CommentCreateRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class CommentPublishingTransactionTest {
    @Autowired CommentPublisher publisher;
    @Autowired JdbcTemplate jdbc;

    @TestConfiguration(proxyBeanMethods = false)
    static class FailureConfig {
        @Bean
        @Primary
        UploadTokenIssuer failingIssuer(JdbcTemplate jdbc) {
            return id -> {
                // 到签发这一步，评论、数字编号和游客头像必须都在当前事务中可见。
                assertThat(jdbc.queryForObject("""
                        SELECT COUNT(*) FROM comments c
                        JOIN comment_numbers n ON n.comment_id = c.id
                        JOIN guest_avatars a ON a.comment_id = c.id
                        WHERE c.id = ?
                        """, Integer.class, id)).isEqualTo(1);
                throw new IllegalStateException("模拟令牌签发失败");
            };
        }
    }

    @Test
    void tokenFailureRollsBackTheEntirePublication() throws IOException {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB), "png", bytes);
        String image = "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes.toByteArray());
        var request = new CommentCreateRequest("Guest", null, null, "Hello", null, image);
        var before = counts();
        assertThatThrownBy(() -> publisher.create("rollback-site", "/article/", request))
                .isInstanceOf(IllegalStateException.class).hasMessage("模拟令牌签发失败");
        assertThat(counts()).isEqualTo(before);
    }

    private List<Long> counts() {
        return List.of("sites", "pages", "comments", "comment_numbers", "guest_avatars").stream()
                .map(table -> jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class))
                .toList();
    }
}
