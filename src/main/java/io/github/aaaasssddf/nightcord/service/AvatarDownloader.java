package io.github.aaaasssddf.nightcord.service;

import java.io.IOException;
import java.net.URI;

/** 下载已通过平台地址校验的头像，调用方负责解析和缩放。 */
@FunctionalInterface
public interface AvatarDownloader {
    byte[] download(URI source) throws IOException;
}
