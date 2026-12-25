package io.github.aaaasssddf.nightcord.service;

import org.springframework.stereotype.Component;

import javax.net.ssl.HttpsURLConnection;
import java.io.IOException;
import java.net.URI;

/** 仅由头像服务使用，地址已按平台校验，下载请求不携带平台令牌。 */
@Component
class HttpAvatarDownloader implements AvatarDownloader {
    private static final int MAX_BYTES = 1024 * 1024;

    @Override
    public byte[] download(URI source) throws IOException {
        var connection = (HttpsURLConnection) source.toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(3000);
        connection.setReadTimeout(3500);
        connection.setUseCaches(false);
        connection.setRequestProperty("Accept", "image/png,image/jpeg,image/gif");
        try {
            if (connection.getResponseCode() != 200 || connection.getContentLengthLong() > MAX_BYTES) {
                throw new IOException("头像请求失败或文件过大");
            }
            try (var input = connection.getInputStream()) {
                byte[] bytes = input.readNBytes(MAX_BYTES + 1);
                if (bytes.length > MAX_BYTES) throw new IOException("头像文件过大");
                return bytes;
            }
        } finally {
            connection.disconnect();
        }
    }
}
