package io.github.aaaasssddf.nightcord.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** 复制时核对附件长度，流的生命周期由调用方管理。 */
final class AttachmentStreams {
    private AttachmentStreams() {}

    static void copyExactly(InputStream data, OutputStream output, long size) throws IOException {
        byte[] buffer = new byte[16384];
        long remaining = size;
        int count;
        while ((count = data.read(buffer)) != -1) {
            if (count > remaining) throw new IOException("Attachment exceeds declared size");
            output.write(buffer, 0, count);
            remaining -= count;
        }
        if (remaining != 0) throw new IOException("Incomplete attachment");
    }
}
