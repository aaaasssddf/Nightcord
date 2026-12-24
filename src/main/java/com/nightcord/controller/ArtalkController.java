package com.nightcord.controller;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.nightcord.controller.FrontendSupport.Media;
import com.nightcord.dto.CommentCreateRequest;
import com.nightcord.dto.CommentView;
import com.nightcord.dto.CommentWindow;
import com.nightcord.security.CurrentAccount;
import com.nightcord.service.CommentService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v2")
public class ArtalkController {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS Z")
            .withZone(ZoneOffset.UTC);
    private final CommentService comments;
    private final FrontendSupport frontend;
    private final CurrentAccount currentAccount;

    public ArtalkController(CommentService comments, FrontendSupport frontend, CurrentAccount currentAccount) {
        this.comments = comments;
        this.frontend = frontend;
        this.currentAccount = currentAccount;
    }

    @GetMapping("/conf")
    public Map<String, Object> config() {
        return Map.of("version", Map.of("app", "Nightcord", "version", "2.11.0", "commit_hash", ""),
                "frontend_conf", Map.of("vote", false, "pvAdd", false, "imgUpload", false,
                        "versionCheck", false, "uaBadge", false, "emoticons", false, "listSort", false));
    }

    @GetMapping("/user")
    public Map<String, ?> user() {
        var account = currentAccount.current();
        if (account.isEmpty()) return Map.of("is_login", false, "notifies_count", 0, "notifies", List.of());
        var user = account.get();
        return Map.of("is_login", true, "notifies_count", 0, "notifies", List.of(), "user", Map.of(
                "id", user.id(), "name", user.nickname(), "email", user.email() == null ? "" : user.email(),
                "link", user.website() == null ? "" : user.website(), "is_admin", "ADMIN".equals(user.role()),
                "badge_name", "", "badge_color", "", "receive_email", false));
    }

    @GetMapping("/notifies")
    public Map<String, ?> notifications() {
        return Map.of("count", 0, "notifies", List.of());
    }

    @GetMapping("/comments/{id}")
    public ResponseEntity<?> detail(@PathVariable long id) {
        var found = comments.findApproved(id);
        if (found.isEmpty()) return ResponseEntity.notFound().build();
        var result = new LinkedHashMap<String, Comment>();
        var comment = found.get();
        var parent = comment.parentNumber() == null ? null : comments.findApproved(comment.parentNumber()).orElse(null);
        var media = frontend.media(parent == null ? List.of(comment) : List.of(comment, parent));
        result.put("comment", render(comment, media.getOrDefault(comment.id(), Media.EMPTY)));
        if (parent != null) result.put("reply_comment", render(parent, media.getOrDefault(parent.id(), Media.EMPTY)));
        return ResponseEntity.ok(result);
    }

    @GetMapping("/comments")
    public Map<String, Object> list(@RequestParam("page_key") String pageKey,
                                    @RequestParam(value = "site_name", required = false) String name,
                                    @RequestParam(defaultValue = "0") long offset,
                                    @RequestParam(defaultValue = "20") int limit,
                                    @RequestParam(value = "flat_mode", defaultValue = "false") boolean flat,
                                    @RequestParam(value = "sort_by", defaultValue = "date_desc") String sort) {
        String site = frontend.site(name);
        var page = comments.listApproved(site, pageKey,
                new CommentWindow(offset, limit, flat, "date_asc".equals(sort), null));
        var media = frontend.media(page.comments());
        return Map.of("comments", page.comments().stream()
                        .map(c -> render(c, media.getOrDefault(c.id(), Media.EMPTY))).toList(),
                "count", page.count(), "roots_count", page.rootsCount(),
                "page", Map.of("key", pageKey, "site_name", site, "admin_only", false, "id", 0,
                        "title", "", "url", "", "pv", 0, "vote_up", 0, "vote_down", 0));
    }

    @PostMapping("/comments")
    public Comment create(@RequestBody Submission body) {
        String site = frontend.site(body.siteName());
        var request = new CommentCreateRequest(body.name(), body.email(), body.link(), body.content(),
                comments.resolveParent(body.rid()));
        return render(comments.submit(site, body.pageKey(), request, null), Media.EMPTY);
    }

    @GetMapping("/stats/page_comment")
    public Map<String, ?> counts(@RequestParam(value = "site_name", required = false) String name,
                                 @RequestParam("page_keys") String keys) {
        return Map.of("data", comments.counts(frontend.site(name), List.of(keys.split(",", -1))));
    }

    private Comment render(CommentView c, Media media) {
        return new Comment(c.publicId(), c.parentNumber() == null ? 0 : c.parentNumber(),
                c.nickname(), FrontendSupport.link(c), c.content() + media.markdown(), FrontendSupport.html(c) + media.html(),
                DATE.format(Instant.ofEpochMilli(c.createdAt())), c.siteKey(), c.articleId(), c.pending(),
                !c.pending(), !c.pending(), c.pinned(), c.userId() == null ? 0 : c.userId());
    }

    public record Submission(@JsonProperty("site_name") String siteName, @JsonProperty("page_key") String pageKey,
                             String name, String email, String link, String content, long rid) {}

    public record Comment(long id, long rid, String nick, String link, String content, String content_marked,
                          String date, String site_name, String page_key, boolean is_pending, boolean visible,
                          boolean is_allow_reply, boolean is_pinned, long user_id) {
        @JsonAnyGetter
        public Map<String, ?> defaults() {
            return Map.of("is_collapsed", false, "is_verified", false,
                    "vote_up", 0, "vote_down", 0, "email_encrypted", "", "ua", "", "page_url", "");
        }
    }
}
