package io.github.aaaasssddf.nightcord.service;

import org.apache.tika.Tika;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Set;

final class AttachmentMedia {
    private static final Tika DETECTOR = new Tika();
    private static final Set<String> MP4_BRANDS = Set.of("isom", "iso2", "iso3", "iso4", "iso5", "iso6",
            "mp41", "mp42", "avc1", "M4V ", "dash", "MSNV");

    private AttachmentMedia() {}

    static String detect(byte[] prefix, long size) {
        if (prefix.length < 16) throw unsupported();
        String detected = DETECTOR.detect(prefix);
        String header = new String(prefix, 0, Math.min(prefix.length, 128), StandardCharsets.ISO_8859_1);
        if (header.startsWith("ftyp", 4)) {
            long boxSize = Integer.toUnsignedLong(ByteBuffer.wrap(prefix).getInt());
            if (boxSize < 16 || boxSize > size - 8) throw unsupported();
            if (MP4_BRANDS.contains(header.substring(8, 12))) return "video/mp4";
            if (detected.equals("audio/mp4")) return detected;
            throw unsupported();
        }
        return switch (detected) {
            case "image/jpeg", "image/png", "image/gif" -> {
                verifyRasterHeader(prefix);
                yield detected;
            }
            case "image/webp" -> {
                if (size < 24 || !header.startsWith("VP8", 12)) throw unsupported();
                yield detected;
            }
            case "audio/mpeg" -> detected;
            case "audio/vnd.wave" -> {
                if (size <= 44 || !header.contains("fmt ")) throw unsupported();
                yield "audio/wav";
            }
            case "audio/opus", "audio/vorbis" -> "audio/ogg";
            case "application/x-matroska", "video/webm" -> {
                if (!header.contains("webm") || !hasWebmVideoTrack(prefix)) throw unsupported();
                yield "video/webm";
            }
            default -> throw unsupported();
        };
    }

    private static boolean hasWebmVideoTrack(byte[] prefix) {
        // 即使没有录到任何视频帧，录制器也可能写入 EBML 文件头，因此还需检查视频编码信息。
        String metadata = new String(prefix, StandardCharsets.ISO_8859_1);
        return metadata.contains("V_VP8") || metadata.contains("V_VP9") || metadata.contains("V_AV1");
    }

    private static void verifyRasterHeader(byte[] prefix) {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(prefix))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw unsupported();
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                if (reader.getWidth(0) <= 0 || reader.getHeight(0) <= 0) throw unsupported();
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException e) {
            throw unsupported();
        }
    }

    private static ResponseStatusException unsupported() {
        return new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unrecognized or unsupported media");
    }
}
