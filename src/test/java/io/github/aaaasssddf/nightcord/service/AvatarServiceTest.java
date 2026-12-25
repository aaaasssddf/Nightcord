package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.entity.AuthBadge;
import io.github.aaaasssddf.nightcord.adapter.GithubPlatformAdapter;
import io.github.aaaasssddf.nightcord.adapter.LoginPlatforms;
import io.github.aaaasssddf.nightcord.adapter.QqPlatformAdapter;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AvatarServiceTest {
    @Test
    void usesOnlyProviderSpecificHostsAndFields() {
        var platforms = new LoginPlatforms(List.of(new GithubPlatformAdapter(), new QqPlatformAdapter()));
        var attributes = Map.<String, Object>of(
                "avatar_url", "https://avatars.githubusercontent.com/u/42?v=4",
                "figureurl_qq_1", "http://thirdqq.qlogo.cn/qqapp/123/EXAMPLE/40");
        assertThat(platforms.avatarSources(AuthBadge.GITHUB, attributes))
                .containsExactly(URI.create("https://avatars.githubusercontent.com/u/42?s=128"));
        assertThat(platforms.avatarSources(AuthBadge.QQ, attributes))
                .containsExactly(URI.create("https://thirdqq.qlogo.cn/qqapp/123/EXAMPLE/40"));
        assertThat(platforms.avatarSources(AuthBadge.GUEST, attributes)).isEmpty();
        assertThat(platforms.avatarSources(AuthBadge.OAUTH2, attributes)).isEmpty();
        for (String invalid : List.of("http://127.0.0.1/image", "https://q.qlogo.cn.example.org/a",
                "https://name@q.qlogo.cn/a", "https://q.qlogo.cn:8080/a", "file:/a", "not a url")) {
            assertThat(platforms.avatarSources(AuthBadge.QQ, Map.of("figureurl_qq_2", invalid))).isEmpty();
        }
    }

    @Test
    void limitsDimensionsAndProducesSquarePng() throws Exception {
        var input = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(480, 240, BufferedImage.TYPE_INT_RGB), "jpeg", input);
        byte[] png = AvatarService.thumbnail(input.toByteArray());
        var image = ImageIO.read(new ByteArrayInputStream(png));
        assertThat(image.getWidth()).isEqualTo(128);
        assertThat(image.getHeight()).isEqualTo(128);
        input.reset();
        ImageIO.write(new BufferedImage(2049, 1, BufferedImage.TYPE_INT_RGB), "png", input);
        assertThatThrownBy(() -> AvatarService.thumbnail(input.toByteArray())).isInstanceOf(IOException.class);
    }
}
