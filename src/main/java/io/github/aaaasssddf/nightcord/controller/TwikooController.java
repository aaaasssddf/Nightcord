package io.github.aaaasssddf.nightcord.controller;

import io.github.aaaasssddf.nightcord.controller.FrontendSupport.Media;
import io.github.aaaasssddf.nightcord.dto.CommentCreateRequest;
import io.github.aaaasssddf.nightcord.dto.CommentView;
import io.github.aaaasssddf.nightcord.dto.CommentWindow;
import io.github.aaaasssddf.nightcord.service.CommentPublisher;
import io.github.aaaasssddf.nightcord.service.CommentQueries;
import io.github.aaaasssddf.nightcord.service.PageViewService;
import org.jsoup.Jsoup;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@FrontendProtocol
@RequestMapping({"/api/twikoo", "/api/twikoo/{site}"})
public class TwikooController {
    private final CommentQueries comments;
    private final CommentPublisher publisher;
    private final PageViewService views;
    private final FrontendSupport frontend;

    public TwikooController(CommentQueries comments, CommentPublisher publisher,
                            PageViewService views, FrontendSupport frontend) {
        this.comments = comments;
        this.publisher = publisher;
        this.views = views;
        this.frontend = frontend;
    }

    @PostMapping
    public Map<String, ?> handle(@PathVariable(required = false) String site, @RequestBody Event body) {
        String key = frontend.site(site);
        if (body.event() == null) throw new IllegalArgumentException("Missing event");
        return switch (body.event()) {
            case "GET_CONFIG" -> Map.of("config", Map.of("AKISMET_KEY", "MANUAL_REVIEW",
                    "COMMENT_PAGE_SIZE", 20, "IS_IP_LOCATION", false));
            case "COMMENT_GET" -> list(key, body);
            case "COMMENT_SUBMIT" -> create(key, body);
            case "COUNTER_GET" -> Map.of("time", views.increment(key, body.url()));
            case "GET_COMMENTS_COUNT" -> Map.of("data", comments.counts(key, body.urls()).entrySet().stream()
                    .map(entry -> Map.of("url", entry.getKey(), "count", entry.getValue())).toList());
            default -> Map.of("code", "UNSUPPORTED_EVENT", "message", "Unsupported Twikoo event");
        };
    }

    private Map<String, ?> list(String site, Event body) {
        var window = CommentWindow.cursor(body.limit() == null ? 20 : body.limit(), body.before());
        var result = comments.listApproved(site, body.url(), window);
        var media = frontend.media(result.comments());
        return Map.of("data", FrontendSupport.<Comment>threads(result, (c, children) ->
                        render(c, children, media.getOrDefault(c.id(), Media.EMPTY))),
                "count", result.count(), "more", result.more());
    }

    private Map<String, ?> create(String site, Event body) {
        String parent = body.pid() == null || body.pid().isBlank() ? body.rid() : body.pid();
        String text = body.comment() == null ? null : Jsoup.parseBodyFragment(body.comment()).body().text();
        var request = new CommentCreateRequest(body.nick(), body.mail(), body.link(), text, parent);
        var saved = publisher.submit(site, body.url(), request, body.rid());
        return Map.of("id", saved.id(), "isSpam", saved.pending());
    }

    private Comment render(CommentView c, List<Comment> replies, Media media) {
        return new Comment(c.id(), c.parentId(), c.rootId(), c.parentName(), c.nickname(),
                FrontendSupport.link(c), FrontendSupport.html(c) + media.html(), c.createdAt(), "", "", 0,
                false, false, c.pinned(), replies, frontend.avatar(c.avatarKey()));
    }

    public record Event(String event, String url, List<String> urls, String nick, String mail, String link,
                        String comment, String pid, String rid, Long before, Integer limit) {}
    public record Comment(String id, String pid, String rid, String ruser, String nick, String link,
                          String comment, long created, String os, String browser, int like,
                          boolean liked, boolean isSpam, boolean top, List<Comment> replies, String avatar) {}
}
