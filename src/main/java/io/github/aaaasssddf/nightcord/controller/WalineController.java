package io.github.aaaasssddf.nightcord.controller;

import io.github.aaaasssddf.nightcord.controller.FrontendSupport.Media;
import io.github.aaaasssddf.nightcord.dto.CommentCreateRequest;
import io.github.aaaasssddf.nightcord.dto.CommentView;
import io.github.aaaasssddf.nightcord.dto.CommentWindow;
import io.github.aaaasssddf.nightcord.service.CommentPublisher;
import io.github.aaaasssddf.nightcord.service.CommentQueries;
import io.github.aaaasssddf.nightcord.service.PageViewService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@FrontendProtocol
@RequestMapping({"", "/waline/{site}"})
public class WalineController {
    private final CommentQueries comments;
    private final CommentPublisher publisher;
    private final PageViewService views;
    private final FrontendSupport frontend;

    public WalineController(CommentQueries comments, CommentPublisher publisher,
                            PageViewService views, FrontendSupport frontend) {
        this.comments = comments;
        this.publisher = publisher;
        this.views = views;
        this.frontend = frontend;
    }

    @GetMapping(value = "/api/comment", params = "!type")
    public Response list(@PathVariable(required = false) String site, @RequestParam String path,
                         @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "10") int pageSize,
                         @RequestParam(defaultValue = "insertedAt_desc") String sortBy) {
        var window = new CommentWindow((page - 1L) * pageSize, pageSize, false,
                "insertedAt_asc".equals(sortBy), null);
        var result = comments.listApproved(frontend.site(site), path, window);
        var media = frontend.media(result.comments());
        return new Response(0, "", Map.of("page", page, "pageSize", pageSize,
                "totalPages", Math.ceilDiv(result.rootsCount(), pageSize), "count", result.count(),
                "data", FrontendSupport.<Comment>threads(result, (c, children) ->
                        render(c, children, media.getOrDefault(c.id(), Media.EMPTY)))));
    }

    @GetMapping(value = "/api/comment", params = "type=count")
    public Response counts(@PathVariable(required = false) String site, @RequestParam String url) {
        var keys = List.of(url.split(",", -1));
        var counts = comments.counts(frontend.site(site), keys);
        return new Response(0, "", keys.stream().map(key -> counts.get(key.trim())).toList());
    }

    @PostMapping("/api/comment")
    public Response create(@PathVariable(required = false) String site, @RequestBody Submission body) {
        String parent = body.pid() == null || body.pid().isBlank() ? body.rid() : body.pid();
        var request = new CommentCreateRequest(body.nick(), body.mail(), body.link(), body.comment(), parent);
        var result = publisher.submit(frontend.site(site), body.url(), request, body.rid());
        return new Response(0, "", render(result, List.of(), Media.EMPTY));
    }

    @GetMapping("/api/article")
    public Response pageViews(@PathVariable(required = false) String site, @RequestParam String path,
                              @RequestParam(defaultValue = "time") String type) {
        if (!"time".equals(type)) throw new IllegalArgumentException("Unsupported article type");
        var keys = List.of(path.split(",", -1));
        var counts = views.counts(frontend.site(site), keys);
        // Waline 按数组下标匹配页面，重复路径也需要保留。
        return new Response(0, "", keys.stream().map(key -> Map.of("time", counts.get(key.trim()))).toList());
    }

    @PostMapping("/api/article")
    public Response recordVisit(@PathVariable(required = false) String site, @RequestBody Article body) {
        if (!"time".equals(body.type()) || !"inc".equals(body.action())) {
            throw new IllegalArgumentException("Unsupported article action");
        }
        long count = views.increment(frontend.site(site), body.path());
        return new Response(0, "", List.of(Map.of("time", count)));
    }

    private Comment render(CommentView c, List<Comment> children, Media media) {
        return new Comment(c.id(), c.parentId(), c.rootId(), c.nickname(), FrontendSupport.link(c),
                FrontendSupport.html(c) + media.html(), c.content(), c.articleId(), c.createdAt(),
                c.pending() ? "waiting" : "approved", c.pinned(),
                c.parentName() == null ? null : Map.of("nick", c.parentName()), children, frontend.avatar(c.avatarKey()));
    }

    public record Article(String path, String type, String action) {}
    public record Submission(String url, String nick, String mail, String link, String comment, String pid, String rid) {}
    public record Response(int errno, String errmsg, Object data) {}
    public record Comment(String objectId, String pid, String rid, String nick, String link, String comment,
                          String orig, String url, long time, String status, boolean sticky, Map<String, String> reply_user,
                          List<Comment> children, String avatar) {}
}
