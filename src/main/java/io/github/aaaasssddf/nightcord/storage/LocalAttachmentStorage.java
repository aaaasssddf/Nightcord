package io.github.aaaasssddf.nightcord.storage;

import io.github.aaaasssddf.nightcord.entity.AttachmentType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.AbstractResource;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Set;
import java.util.UUID;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.WRITE;

@AttachmentStorageAdapter(type = "local", matchIfMissing = true)
public class LocalAttachmentStorage implements AttachmentStorage {
    private static final Set<AttachmentType> SUPPORTED_TYPES = Set.of(AttachmentType.values());
    private final Path root;

    public LocalAttachmentStorage(@Value("${nightcord.storage.root:./nightcord-files}") String root) {
        if (root.isBlank()) throw new IllegalArgumentException("Missing attachment storage directory");
        this.root = Path.of(root).toAbsolutePath().normalize();
    }

    @Override
    public Set<AttachmentType> supportedTypes() {
        return SUPPORTED_TYPES;
    }

    private Path path(UUID id) throws IOException {
        if (!Files.readAttributes(root, BasicFileAttributes.class, NOFOLLOW_LINKS).isDirectory()) {
            throw new IOException("Invalid attachment storage directory");
        }
        return root.resolve(id.toString());
    }

    @Override
    public void save(UUID id, InputStream data, long size) throws IOException {
        Files.createDirectories(root);
        Path file = path(id);
        var stream = Files.newOutputStream(file, CREATE_NEW, WRITE, NOFOLLOW_LINKS);
        try (stream) {
            byte[] buffer = new byte[16384];
            long remaining = size;
            int n;
            while ((n = data.read(buffer)) != -1) {
                remaining -= n;
                if (remaining < 0) throw new IOException("Attachment exceeds declared size");
                stream.write(buffer, 0, n);
            }
            if (remaining != 0) throw new IOException("Incomplete attachment");
        } catch (IOException | RuntimeException error) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException cleanup) {
                error.addSuppressed(cleanup);
            }
            throw error;
        }
    }

    @Override
    public Resource open(UUID id) throws IOException {
        Path file = path(id);
        var attributes = Files.readAttributes(file, BasicFileAttributes.class, NOFOLLOW_LINKS);
        if (!attributes.isRegularFile()) throw new NoSuchFileException(id.toString());
        return new AbstractResource() {
            @Override
            public InputStream getInputStream() throws IOException {
                return Files.newInputStream(path(id), NOFOLLOW_LINKS);
            }

            @Override
            public long contentLength() {
                return attributes.size();
            }

            @Override
            public String getDescription() {
                return "Attachment " + id;
            }
        };
    }

    @Override
    public void delete(UUID id) throws IOException {
        try {
            Files.delete(path(id));
        } catch (NoSuchFileException missing) {
            // 文件或整个存储目录不存在时，删除已完成。
        }
    }
}
