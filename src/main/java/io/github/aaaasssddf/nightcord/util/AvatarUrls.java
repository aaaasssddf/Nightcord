package io.github.aaaasssddf.nightcord.util;

public final class AvatarUrls {
    private AvatarUrls() {}

    public static String path(String key) {
        return key == null ? null : "/api/avatars/" + key;
    }
}
