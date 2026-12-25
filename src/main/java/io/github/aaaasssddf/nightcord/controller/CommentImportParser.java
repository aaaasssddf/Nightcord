package io.github.aaaasssddf.nightcord.controller;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.aaaasssddf.nightcord.dto.CommentImportBatch;
import io.github.aaaasssddf.nightcord.dto.CommentImportBatch.Entry;
import io.github.aaaasssddf.nightcord.entity.CommentStatus;
import jakarta.validation.Validator;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Component;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Component
class CommentImportParser {
    enum Format { NIGHTCORD, ARTALK, WALINE, TWIKOO }

    private static final int MAX_COMMENTS = 500;
    private static final Set<String> OPTIONS = Set.of("siteKey", "source", "format", "dryRun", "comments");
    private final Validator validator;

    CommentImportParser(Validator validator) {
        this.validator = validator;
    }

    CommentImportBatch parse(JsonNode input) {
        if (input == null || !input.isObject() || !input.path("comments").isArray() || input.get("comments").isEmpty()) {
            throw new IllegalArgumentException("Expected a non-empty comments array");
        }
        if (input.get("comments").size() > MAX_COMMENTS) throw new IllegalArgumentException("At most 500 comments per import");
        input.fieldNames().forEachRemaining(name -> {
            if (!OPTIONS.contains(name)) throw new IllegalArgumentException("Unsupported import option");
        });
        if (input.has("dryRun") && !input.get("dryRun").isBoolean()) {
            throw new IllegalArgumentException("dryRun must be a boolean");
        }
        String site = required(text(input, "siteKey"), 100, "siteKey");
        String name = text(input, "format");
        Format format;
        try {
            format = name == null ? Format.NIGHTCORD : Format.valueOf(name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unsupported) {
            throw new IllegalArgumentException("Unsupported comment format");
        }
        String source = input.has("source") ? required(text(input, "source"), 64, "source")
                : format.name().toLowerCase(Locale.ROOT);
        var entries = new LinkedHashMap<String, Entry>();
        collect(input.get("comments"), format, entries, null, 0);
        return new CommentImportBatch(site, source, input.path("dryRun").asBoolean(false), entries);
    }

    private void collect(JsonNode rows, Format format, Map<String, Entry> entries, Entry container, int depth) {
        if (!rows.isArray() || depth > 32) throw new IllegalArgumentException("Invalid nested comment array");
        for (JsonNode row : rows) {
            if (entries.size() >= MAX_COMMENTS) throw new IllegalArgumentException("At most 500 comments per import");
            int index = entries.size() + 1;
            Entry entry;
            try {
                if (!row.isObject()) throw new IllegalArgumentException("Expected a comment object");
                entry = parseEntry(row, format, container);
                if (entries.putIfAbsent(entry.externalId(), entry) != null) {
                    throw new IllegalArgumentException("Duplicate external id");
                }
            } catch (IllegalArgumentException invalid) {
                throw new IllegalArgumentException("Comment " + index + ": " + invalid.getMessage());
            }
            for (String field : new String[]{"children", "replies"}) {
                if (row.hasNonNull(field)) collect(row.get(field), format, entries, entry, depth + 1);
            }
        }
    }

    private Entry parseEntry(JsonNode row, Format format, Entry container) {
        boolean nativeFormat = format == Format.NIGHTCORD;
        boolean artalk = format == Format.ARTALK;
        boolean web = format == Format.WALINE || format == Format.TWIKOO;
        String id = switch (format) {
            case NIGHTCORD -> id(row, "externalId", "id");
            case ARTALK -> id(row, "id");
            case WALINE -> id(row, "objectId", "id");
            case TWIKOO -> id(row, "_id", "id");
        };
        String article = text(row, nativeFormat ? "articleId" : (artalk ? "page_key" : "url"));
        String parent = nativeFormat ? id(row, "parentExternalId", "parentId") : id(row, artalk ? "rid" : "pid");
        String root = nativeFormat ? id(row, "rootExternalId", "rootId") : web ? id(row, "rid") : null;
        if (container != null) {
            if (article == null) article = container.articleId();
            if (!container.articleId().equals(article)) throw new IllegalArgumentException("Mismatched nested article");
            if (parent == null) parent = container.externalId();
            String containerRoot = container.parentId() == null ? container.externalId() : container.rootId();
            if (containerRoot != null) {
                if (root != null && !root.equals(containerRoot)) throw new IllegalArgumentException("Mismatched nested root");
                root = containerRoot;
            }
        }
        if (parent == null) parent = root;
        String nick = nativeFormat ? text(row, "nickname") : text(row, "nick", "name");
        String email = text(row, web ? "mail" : "email");
        String link = text(row, nativeFormat ? "website" : "link");
        String body = web ? text(row, "orig") : text(row, "content");
        if (web && body == null) {
            String html = required(text(row, "comment"), 100_000, "comment");
            body = Jsoup.parseBodyFragment(html).body().text();
        }
        Long created = timestamp(row, "createdAt", "created_at", "insertedAt", "created", "date", "time");
        Long updated = timestamp(row, "updatedAt", "updated_at", "updated");
        if (created == null) created = updated;
        if (updated != null && updated < created) throw new IllegalArgumentException("updatedAt precedes createdAt");
        var entry = new Entry(required(id, 200, "externalId"), required(article, 200, "articleId"), parent, root,
                required(nick, 100, "nickname"), limited(email, 254, "email"), limited(link, 2048, "website"),
                required(body, 10000, "content"), status(row, format), created, updated);
        if (!validator.validate(entry).isEmpty()) throw new IllegalArgumentException("Invalid comment email");
        return entry;
    }

    private static CommentStatus status(JsonNode row, Format format) {
        String state = text(row, "status");
        Boolean pending = flag(row, "is_pending");
        Boolean spam = flag(row, "isSpam");
        if (Boolean.TRUE.equals(flag(row, "is_deleted")) || !row.path("deleted_at").asText("").isBlank()) {
            return CommentStatus.DELETED;
        }
        if (Boolean.TRUE.equals(spam) || Boolean.TRUE.equals(flag(row, "is_spam"))) return CommentStatus.SPAM;
        if (Boolean.TRUE.equals(pending) || Boolean.FALSE.equals(flag(row, "visible"))
                || Boolean.TRUE.equals(flag(row, "is_collapsed")) || Boolean.TRUE.equals(flag(row, "page_admin_only"))) {
            return CommentStatus.PENDING;
        }
        if (state != null) {
            return switch (state.toUpperCase(Locale.ROOT)) {
                case "WAITING", "PENDING" -> CommentStatus.PENDING;
                case "APPROVED" -> CommentStatus.APPROVED;
                case "REJECTED" -> CommentStatus.REJECTED;
                case "SPAM" -> CommentStatus.SPAM;
                case "DELETED" -> CommentStatus.DELETED;
                default -> throw new IllegalArgumentException("Invalid status");
            };
        }
        if ((format == Format.ARTALK && Boolean.FALSE.equals(pending))
                || (format == Format.TWIKOO && Boolean.FALSE.equals(spam))) return CommentStatus.APPROVED;
        return CommentStatus.PENDING;
    }

    private static Boolean flag(JsonNode row, String name) {
        if (!row.hasNonNull(name)) return null;
        return switch (row.get(name).asText().toLowerCase(Locale.ROOT)) {
            case "1", "true" -> true;
            case "0", "false" -> false;
            default -> throw new IllegalArgumentException("Invalid " + name);
        };
    }

    private static String id(JsonNode row, String... keys) {
        for (String key : keys) {
            if (!row.hasNonNull(key)) continue;
            JsonNode value = row.get(key);
            if (value.has("$oid")) value = value.get("$oid");
            if (!value.isTextual() && !value.isIntegralNumber()) throw new IllegalArgumentException("Invalid " + key);
            String id = value.asText().strip();
            if (!id.isEmpty() && !"0".equals(id)) return limited(id, 200, key);
        }
        return null;
    }

    private static String text(JsonNode row, String... keys) {
        for (String key : keys) {
            if (!row.hasNonNull(key)) continue;
            if (!row.get(key).isTextual()) throw new IllegalArgumentException("Invalid " + key);
            String value = row.get(key).textValue().strip();
            if (!value.isEmpty()) return value;
        }
        return null;
    }

    private static String required(String value, int max, String name) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing " + name);
        return limited(value, max, name);
    }

    private static String limited(String value, int max, String name) {
        if (value != null && (value.length() > max || value.indexOf('\0') >= 0)) {
            throw new IllegalArgumentException("Invalid " + name);
        }
        return value;
    }

    private static Long timestamp(JsonNode row, String... keys) {
        for (String key : keys) {
            if (!row.hasNonNull(key)) continue;
            JsonNode value = row.get(key);
            if (value.has("$date")) value = value.get("$date");
            String raw = value.asText().trim();
            if (raw.isEmpty() && value.isTextual()) continue;
            try {
                if (raw.matches("[0-9]{1,13}")) return Long.parseLong(raw) * (raw.length() == 10 ? 1000L : 1L);
                String iso = raw.replaceFirst(" ", "T").replaceFirst(" ?([+-]\\d{2})(\\d{2})$", "$1:$2");
                if (iso.endsWith("Z") || iso.matches(".*[+-]\\d\\d:\\d\\d$")) {
                    return OffsetDateTime.parse(iso).toInstant().toEpochMilli();
                }
                return LocalDateTime.parse(iso).toInstant(ZoneOffset.UTC).toEpochMilli();
            } catch (DateTimeException | ArithmeticException invalid) {
                throw new IllegalArgumentException("Invalid " + key);
            }
        }
        return null;
    }
}
