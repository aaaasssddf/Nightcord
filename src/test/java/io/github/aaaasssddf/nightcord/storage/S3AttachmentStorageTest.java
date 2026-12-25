package io.github.aaaasssddf.nightcord.storage;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.NoSuchFileException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class S3AttachmentStorageTest {
    private final UUID id = UUID.randomUUID();
    private final byte[] bytes = {1, 2, 3};
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private S3Client client;
    private AttachmentStorage storage;
    private byte[] object;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::respond);
        server.start();
        client = S3Client.builder()
                .endpointOverride(URI.create("http://127.0.0.1:" + server.getAddress().getPort()))
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test")))
                // 本机模拟服务只处理原始字节，不解析 AWS 分块签名和校验尾部。
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true)
                        .chunkedEncodingEnabled(false).build())
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .build();
        storage = new S3AttachmentStorage(client, "nightcord", "site/files");
    }

    @AfterEach
    void stop() {
        if (client != null) client.close();
        if (server != null) server.stop(0);
    }

    @Test
    void createsExclusivelyAndReopensTheOriginalBytes() throws IOException {
        storage.save(id, new ByteArrayInputStream(bytes), bytes.length);
        assertThatThrownBy(() -> storage.save(id, new ByteArrayInputStream(new byte[]{9}), 1))
                .isInstanceOf(FileAlreadyExistsException.class);

        var resource = storage.open(id);
        assertThat(resource.contentLength()).isEqualTo(bytes.length);
        assertThat(requests).containsExactly("PUT", "PUT", "HEAD");
        assertThat(resource.getContentAsByteArray()).isEqualTo(bytes);
        assertThat(resource.getContentAsByteArray()).isEqualTo(bytes);
        assertThat(requests).endsWith("GET", "GET");

        storage.delete(id);
        storage.delete(id);
        assertThatThrownBy(() -> storage.open(id)).isInstanceOf(NoSuchFileException.class);
    }

    @Test
    void rejectsLengthMismatchBeforeUploading() {
        for (long size : new long[]{bytes.length - 1, bytes.length + 1}) {
            assertThatThrownBy(() -> storage.save(id, new ByteArrayInputStream(bytes), size))
                    .isInstanceOf(IOException.class);
        }
        assertThat(requests).isEmpty();
    }

    @Test
    void distinguishesMissingObjectsFromAccessDenied() {
        assertThatThrownBy(() -> storage.open(id)).isInstanceOf(NoSuchFileException.class);
        assertThatThrownBy(() -> storage.open(UUID.randomUUID()))
                .isInstanceOf(IOException.class).isNotInstanceOf(NoSuchFileException.class);
    }

    // 只允许访问本次测试的对象，访问其他路径一律返回 403。
    private void respond(HttpExchange exchange) throws IOException {
        try (exchange) {
            requests.add(exchange.getRequestMethod());
            if (!exchange.getRequestURI().getPath().equals("/nightcord/site/files/" + id)) {
                exchange.sendResponseHeaders(403, -1);
                return;
            }
            switch (exchange.getRequestMethod()) {
                case "PUT" -> {
                    byte[] body = exchange.getRequestBody().readAllBytes();
                    if (!"*".equals(exchange.getRequestHeaders().getFirst("If-None-Match"))) {
                        exchange.sendResponseHeaders(400, -1);
                    } else if (object != null) {
                        exchange.sendResponseHeaders(412, -1);
                    } else {
                        object = body;
                        exchange.sendResponseHeaders(200, -1);
                    }
                }
                case "HEAD" -> {
                    if (object != null) exchange.getResponseHeaders().set("Content-Length", String.valueOf(object.length));
                    exchange.sendResponseHeaders(object == null ? 404 : 200, -1);
                }
                case "GET" -> {
                    if (object == null) {
                        exchange.sendResponseHeaders(404, -1);
                    } else {
                        exchange.sendResponseHeaders(200, object.length);
                        exchange.getResponseBody().write(object);
                    }
                }
                case "DELETE" -> {
                    object = null;
                    exchange.sendResponseHeaders(204, -1);
                }
                default -> exchange.sendResponseHeaders(405, -1);
            }
        }
    }
}
