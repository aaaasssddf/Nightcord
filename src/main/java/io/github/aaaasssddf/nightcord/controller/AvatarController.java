package io.github.aaaasssddf.nightcord.controller;

import io.github.aaaasssddf.nightcord.service.AvatarQueries;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

@RestController
public class AvatarController {
    private final AvatarQueries avatars;

    AvatarController(AvatarQueries avatars) {
        this.avatars = avatars;
    }

    @GetMapping(value = "/api/avatars/{key}", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> avatar(@PathVariable UUID key) {
        return avatars.find(key)
                .map(bytes -> ResponseEntity.ok().contentType(MediaType.IMAGE_PNG)
                        .cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePublic()).body(bytes))
                .orElseGet(() -> guestAvatar(avatars.findVisibleGuest(key)));
    }

    @GetMapping(value = "/api/admin/comments/{id}/avatar", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> preview(@PathVariable UUID id) {
        return guestAvatar(avatars.findGuestForModeration(id));
    }

    private ResponseEntity<byte[]> guestAvatar(Optional<byte[]> image) {
        return image.map(bytes -> ResponseEntity.ok().contentType(MediaType.IMAGE_PNG)
                        .cacheControl(CacheControl.noStore()).body(bytes))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
