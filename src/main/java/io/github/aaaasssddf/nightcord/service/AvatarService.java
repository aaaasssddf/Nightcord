package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.adapter.LoginPlatforms;
import io.github.aaaasssddf.nightcord.entity.Account;
import io.github.aaaasssddf.nightcord.repository.AvatarRepository;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
class AvatarService implements AvatarQueries, GuestAvatars, ProfileAvatarUpdater {
    private static final int MAX_GUEST_BYTES = 96 * 1024;
    private static final String PNG = "data:image/png;base64,";
    private static final String JPEG = "data:image/jpeg;base64,";
    private final AvatarRepository avatars;
    private final AvatarDownloader downloader;
    private final LoginPlatforms platforms;

    AvatarService(AvatarRepository avatars, AvatarDownloader downloader, LoginPlatforms platforms) {
        this.avatars = avatars;
        this.downloader = downloader;
        this.platforms = platforms;
    }

    @Override
    public Optional<byte[]> find(UUID key) {
        return avatars.find(key.toString());
    }

    @Override
    public Optional<byte[]> findVisibleGuest(UUID id) {
        return avatars.findVisibleGuest(id.toString());
    }

    @Override
    public Optional<byte[]> findGuestForModeration(UUID id) {
        return avatars.findGuestForModeration(id.toString());
    }

    @Override
    public void saveGuest(String commentId, byte[] png) {
        avatars.saveGuest(commentId, png);
    }

    /** 游客只能提交小图，先限制编码长度，再按图片内容校验实际格式和尺寸。 */
    @Override
    public byte[] prepareGuest(String data) {
        if (data == null || data.isEmpty()) return null;
        String prefix = data.startsWith(PNG) ? PNG : data.startsWith(JPEG) ? JPEG : null;
        if (prefix == null || data.length() - prefix.length() > 4 * (MAX_GUEST_BYTES / 3)) {
            throw new IllegalArgumentException("请使用不超过 96 KiB 的 PNG 或 JPEG 头像");
        }
        try {
            byte[] bytes = Base64.getDecoder().decode(data.substring(prefix.length()));
            return thumbnail(bytes, prefix.equals(PNG) ? "png" : "jpeg", 512);
        } catch (IOException | RuntimeException invalid) {
            throw new IllegalArgumentException("头像无效，请使用宽高不超过 512 像素的 PNG 或 JPEG 图片");
        }
    }

    /** 登录事务完成后再访问图片服务。失败时保留之前的头像。 */
    @Override
    public boolean refresh(Account user, Map<String, Object> attributes) {
        for (var source : platforms.avatarSources(user.authProvider(), attributes)) {
            byte[] png;
            try {
                png = thumbnail(downloader.download(source));
            } catch (IOException | RuntimeException unavailable) {
                // 不记录含有 QQ OpenID 的图片地址或第三方异常消息。
                continue;
            }
            if (user.avatarKey() != null && avatars.find(user.avatarKey())
                    .filter(previous -> Arrays.equals(previous, png)).isPresent()) return false;
            avatars.save(user.id(), UUID.randomUUID().toString(), png);
            return true;
        }
        return false;
    }

    /** 解码前限制像素尺寸，只取首帧并重新编码，丢弃原图元数据。 */
    static byte[] thumbnail(byte[] bytes) throws IOException {
        return thumbnail(bytes, null, 2048);
    }

    private static byte[] thumbnail(byte[] bytes, String expectedFormat, int maxSize) throws IOException {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("无法识别头像");
            var reader = readers.next();
            try {
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (expectedFormat != null && !expectedFormat.equals(format)) throw new IOException("头像格式不符");
                switch (format) {
                    case "png", "jpeg", "gif" -> {}
                    default -> throw new IOException("不支持的头像格式");
                }
                reader.setInput(input, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > maxSize || height > maxSize) throw new IOException("头像尺寸无效");
                int crop = Math.min(width, height), size = Math.min(128, crop);
                int x = (width - crop) / 2, y = (height - crop) / 2;
                var result = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
                var graphics = result.createGraphics();
                try {
                    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                    graphics.drawImage(reader.read(0), 0, 0, size, size, x, y, x + crop, y + crop, null);
                } finally {
                    graphics.dispose();
                }
                var output = new ByteArrayOutputStream();
                ImageIO.write(result, "png", output);
                return output.toByteArray();
            } finally {
                reader.dispose();
            }
        }
    }
}
