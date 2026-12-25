package io.github.aaaasssddf.nightcord.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.AbstractResource;
import org.springframework.core.io.Resource;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.util.UUID;

/** 私有桶中的对象只保存附件内容，访问权限和响应类型仍由应用决定。 */
@AttachmentStorageAdapter(type = "s3")
public class S3AttachmentStorage implements AttachmentStorage {
    private static final Logger LOG = LoggerFactory.getLogger(S3AttachmentStorage.class);
    private final S3Client client;
    private final String bucket;
    private final String prefix;

    public S3AttachmentStorage(S3Client client,
                               @Value("${nightcord.storage.s3.bucket}") String bucket,
                               @Value("${nightcord.storage.s3.prefix}") String prefix) {
        if (bucket.isBlank()) throw new IllegalArgumentException("S3 存储桶名称不能为空");
        this.client = client;
        this.bucket = bucket.strip();
        String path = prefix.strip().replaceAll("^/+|/+$", "");
        this.prefix = path.isEmpty() ? "" : path + "/";
    }

    @Override
    public void save(UUID id, InputStream data, long size) throws IOException {
        String key = prefix + id;
        // 完成长度校验后再上传，SDK 重试时可以从头读取同一份内容。
        var file = Files.createTempFile("nightcord-upload-", ".tmp");
        try {
            try (var output = Files.newOutputStream(file)) {
                AttachmentStreams.copyExactly(data, output, size);
            }
            client.putObject(request -> request.bucket(bucket).key(key)
                    .contentType("application/octet-stream").ifNoneMatch("*"), file);
        } catch (SdkException error) {
            if (error instanceof S3Exception s3 && s3.statusCode() == 412) {
                var conflict = new FileAlreadyExistsException(key);
                conflict.initCause(error);
                throw conflict;
            }
            throw new IOException("S3 附件上传失败", error);
        } finally {
            try {
                Files.deleteIfExists(file);
            } catch (IOException error) {
                // 上传已成功时不能因清理失败中断服务层登记的回滚补偿。
                LOG.warn("无法清理附件临时文件 {}", file, error);
            }
        }
    }

    @Override
    public Resource open(UUID id) throws IOException {
        String key = prefix + id;
        long length;
        try {
            // 返回资源前确认对象存在，此时附件服务仍能将缺失转换为 404。
            var head = client.headObject(request -> request.bucket(bucket).key(key));
            if (head.contentLength() == null) throw new IOException("S3 未返回附件长度");
            length = head.contentLength();
        } catch (SdkException error) {
            if (error instanceof S3Exception s3 && s3.statusCode() == 404) {
                var missing = new NoSuchFileException(key);
                missing.initCause(error);
                throw missing;
            }
            throw new IOException("读取 S3 附件信息失败", error);
        }
        return new AbstractResource() {
            @Override
            public InputStream getInputStream() throws IOException {
                try {
                    return client.getObject(request -> request.bucket(bucket).key(key));
                } catch (SdkException error) {
                    throw new IOException("读取 S3 附件失败", error);
                }
            }

            @Override
            public long contentLength() {
                return length;
            }

            @Override
            public String getDescription() {
                return "S3 attachment " + id;
            }
        };
    }

    @Override
    public void delete(UUID id) throws IOException {
        try {
            client.deleteObject(request -> request.bucket(bucket).key(prefix + id));
        } catch (NoSuchKeyException ignored) {
            // 部分兼容服务对已删除的对象返回 NoSuchKey。
        } catch (SdkException error) {
            throw new IOException("删除 S3 附件失败", error);
        }
    }
}
