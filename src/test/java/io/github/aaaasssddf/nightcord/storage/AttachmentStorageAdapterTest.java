package io.github.aaaasssddf.nightcord.storage;

import io.github.aaaasssddf.nightcord.entity.AttachmentType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.NoUniqueBeanDefinitionException;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AttachmentStorageAdapterTest {
    // 像附件服务一样通过构造器依赖唯一的存储实现。
    record Client(AttachmentStorage storage) {}

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(LocalAttachmentStorage.class, MemoryStorage.class, Client.class);

    @Test
    void localIsTheOnlyDefault() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(AttachmentStorage.class);
            var storage = context.getBean(Client.class).storage();
            assertThat(storage).isInstanceOf(LocalAttachmentStorage.class);
            assertThat(storage.supportedTypes()).containsExactlyInAnyOrder(AttachmentType.values());
        });
    }

    @Test
    void adapterWithoutADeclarationRetainsOnlyTheOriginalMediaTypes() {
        assertThat(new MemoryStorage().supportedTypes()).containsExactlyInAnyOrder(
                AttachmentType.IMAGE, AttachmentType.AUDIO, AttachmentType.VIDEO);
    }

    @Test
    void localTreatsAnUncreatedDirectoryAsAnAbsentObject(@TempDir Path root) throws IOException {
        var directory = root.resolve("files");
        var storage = new LocalAttachmentStorage(directory.toString());
        var id = UUID.randomUUID();
        assertThatThrownBy(() -> storage.open(id)).isInstanceOf(NoSuchFileException.class);
        storage.delete(id);
        assertThat(directory).doesNotExist();
    }

    @Test
    void selectsAnAdditionalAdapterWithoutInitializingLocalStorage() {
        // 空目录会使本地存储构造失败，选择其他存储时无需配置本地目录。
        runner.withPropertyValues("nightcord.storage.type=memory", "nightcord.storage.root=").run(context -> {
            assertThat(context).hasSingleBean(AttachmentStorage.class).doesNotHaveBean(LocalAttachmentStorage.class);
            var storage = context.getBean(Client.class).storage();
            var id = UUID.randomUUID();
            byte[] bytes = {1, 2, 3};
            storage.save(id, new ByteArrayInputStream(bytes), bytes.length);
            assertThat(storage.open(id).getContentAsByteArray()).isEqualTo(bytes);
            storage.delete(id);
            storage.delete(id);
            assertThatThrownBy(() -> storage.open(id)).isInstanceOf(NoSuchFileException.class);
        });
    }

    @Test
    void unknownAdapterDoesNotSilentlyWriteToLocalStorage() {
        runner.withPropertyValues("nightcord.storage.type=missing").run(context ->
                assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(NoSuchBeanDefinitionException.class));
    }

    @Test
    void refusesTwoAdaptersWithTheSelectedName() {
        runner.withUserConfiguration(DuplicateMemoryStorage.class)
                .withPropertyValues("nightcord.storage.type=memory").run(context ->
                        assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(NoUniqueBeanDefinitionException.class));
    }

    @TestComponent
    @AttachmentStorageAdapter(type = "memory")
    static class MemoryStorage implements AttachmentStorage {
        private final Map<UUID, byte[]> files = new HashMap<>();

        @Override
        public void save(UUID id, InputStream data, long size) throws IOException {
            byte[] bytes = data.readAllBytes();
            if (bytes.length != size || files.putIfAbsent(id, bytes) != null) throw new IOException("写入失败");
        }

        @Override
        public Resource open(UUID id) throws IOException {
            byte[] bytes = files.get(id);
            if (bytes == null) throw new NoSuchFileException(id.toString());
            return new ByteArrayResource(bytes);
        }

        @Override
        public void delete(UUID id) {
            files.remove(id);
        }
    }

    @TestComponent
    @AttachmentStorageAdapter(type = "memory")
    static class DuplicateMemoryStorage extends MemoryStorage {}
}
