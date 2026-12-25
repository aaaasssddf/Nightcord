package io.github.aaaasssddf.nightcord.storage;

import org.springframework.core.io.Resource;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

public interface AttachmentStorage {
    void save(UUID id, InputStream data, long size) throws IOException;

    Resource open(UUID id) throws IOException;

    void delete(UUID id) throws IOException;
}
