package io.github.aaaasssddf.nightcord.controller;

import io.github.aaaasssddf.nightcord.dto.AttachmentInfo;
import io.github.aaaasssddf.nightcord.dto.CommentPage;
import io.github.aaaasssddf.nightcord.dto.CommentView;
import io.github.aaaasssddf.nightcord.service.AttachmentMetadata;
import io.github.aaaasssddf.nightcord.util.AvatarUrls;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import org.springframework.web.util.HtmlUtils;

import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

@Component
public class FrontendSupport {
    private final String defaultSite;
    private final AttachmentMetadata attachments;
    private final String publicUrl;

    public FrontendSupport(@Value("${nightcord.default-site}") String defaultSite,
                           @Value("${nightcord.public-url}") String publicUrl, AttachmentMetadata attachments) {
        this.defaultSite = defaultSite;
        this.attachments = attachments;
        this.publicUrl = publicUrl.trim().replaceAll("/+$", "");
        if (!this.publicUrl.isBlank() && !this.publicUrl.matches("https?://[A-Za-z0-9.\\[\\]:_-]+(?:/[A-Za-z0-9._~-]+)*")) {
            throw new IllegalArgumentException("Invalid NIGHTCORD_PUBLIC_URL");
        }
    }

    public String site(String name) {
        return name == null || name.isBlank() ? defaultSite : name.trim();
    }

    public static String link(CommentView comment) {
        String value = comment.website();
        if (value == null || value.isBlank()) return "";
        try {
            URI uri = URI.create(value);
            return uri.getHost() != null && ("https".equalsIgnoreCase(uri.getScheme())
                    || "http".equalsIgnoreCase(uri.getScheme())) ? uri.toASCIIString() : "";
        } catch (IllegalArgumentException ignored) {
            return "";
        }
    }

    public static String html(CommentView comment) {
        return HtmlUtils.htmlEscape(comment.content(), "UTF-8")
                .replace("\r\n", "\n").replace("\n", "<br>");
    }

    public record Media(String html, String markdown) {
        public static final Media EMPTY = new Media("", "");
    }

    public String publicBase() {
        return publicUrl.isEmpty()
                ? ServletUriComponentsBuilder.fromCurrentContextPath().build().encode().toUriString() : publicUrl;
    }

    public String avatar(String key) {
        return key == null ? null : publicBase() + AvatarUrls.path(key);
    }

    public Map<String, Media> media(List<CommentView> items) {
        if (items.isEmpty()) return Map.of();
        var files = attachments.metadata(items.stream().map(CommentView::id).toList());
        if (files.isEmpty()) return Map.of();
        String base = publicBase();
        var result = new HashMap<String, Media>();
        files.forEach((id, group) -> result.put(id, renderMedia(base, group)));
        return result;
    }

    private Media renderMedia(String base, List<AttachmentInfo> files) {
        var html = new StringBuilder();
        var markdown = new StringBuilder();
        for (var file : files) {
            String url = base + file.url();
            String src = HtmlUtils.htmlEscape(url, "UTF-8");
            String type = file.mediaType().split("/", 2)[0];
            String label = switch (type) {
                case "image" -> "图片";
                case "audio" -> "音频";
                default -> "视频";
            };
            boolean image = "image".equals(type);
            markdown.append(image ? "\n\n![" : "\n\n[").append(label).append("](").append(url).append(")");
            if (image) {
                html.append("<br><img loading=\"lazy\" alt=\"图片\" src=\"").append(src).append("\">");
            } else {
                String tag = "audio".equals(type) ? "audio" : "video";
                html.append("<br><").append(tag).append(" controls preload=\"none\" src=\"").append(src)
                        .append("\"></").append(tag).append("><a href=\"").append(src).append("\">")
                        .append(label).append("</a>");
            }
        }
        return new Media(html.toString(), markdown.toString());
    }

    public static <T> List<T> threads(CommentPage page, BiFunction<CommentView, List<T>, T> render) {
        var replies = page.comments().stream()
                .filter(item -> item.rootId() != null)
                .collect(Collectors.groupingBy(CommentView::rootId,
                        Collectors.mapping(item -> render.apply(item, List.of()), Collectors.toList())));
        return page.comments().stream()
                .filter(item -> item.rootId() == null)
                .map(root -> render.apply(root, replies.getOrDefault(root.id(), List.of())))
                .toList();
    }
}
