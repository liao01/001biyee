package com.jiawa.lyw.controller.web;

import com.jiawa.lyw.config.StorageProperties;
import com.jiawa.lyw.service.PublicPostImages;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;

/** Historical post image URLs remain readable only while linked to a public post. */
@RestController
public class PostMediaController {
    private final StorageProperties storage;
    private final PublicPostImages images;
    public PostMediaController(StorageProperties storage, PublicPostImages images) { this.storage = storage; this.images = images; }

    @GetMapping("/uploads/{name:.+}")
    public ResponseEntity<Resource> image(@PathVariable String name) {
        if (!validName(name) || !images.isPublic("/uploads/" + name))
            return ResponseEntity.notFound().build();
        return read(storage.postsDir(), name);
    }

    @GetMapping("/uploads/avatar/{name:.+}")
    public ResponseEntity<Resource> avatar(@PathVariable String name) {
        return validName(name) ? read(storage.avatarsDir(), name) : ResponseEntity.notFound().build();
    }

    @GetMapping("/uploads/location/{name:.+}")
    public ResponseEntity<Resource> location(@PathVariable String name) {
        return validName(name) ? read(storage.locationsDir(), name) : ResponseEntity.notFound().build();
    }

    private static boolean validName(String name) {
        return name.length() <= 200 && name.matches("[A-Za-z0-9_-]+\\.(?i:png|jpg|jpeg|gif|webp)");
    }

    private static ResponseEntity<Resource> read(Path root, String name) {
        String suffix = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        MediaType type = switch (suffix) {
            case "png" -> MediaType.IMAGE_PNG;
            case "jpg", "jpeg" -> MediaType.IMAGE_JPEG;
            case "gif" -> MediaType.IMAGE_GIF;
            case "webp" -> MediaType.parseMediaType("image/webp");
            default -> throw new IllegalStateException("图片格式无效");
        };
        Path file = root.resolve(name).normalize();
        if (!root.equals(file.getParent()) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
            return ResponseEntity.notFound().build();
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header("X-Content-Type-Options", "nosniff").contentType(type).body(new FileSystemResource(file));
    }
}
