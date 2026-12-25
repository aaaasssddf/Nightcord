# 新增评论系统前端适配

[返回二次开发指南](README.md) · [已有组件的接入方式](../../README.md#接入已有博客)

先确认评论组件能否自定义请求。若能直接调用 Nightcord 的[原生评论接口](../../src/main/java/io/github/aaaasssddf/nightcord/controller/CommentController.java)，前端只需处理请求和渲染。若要保持原版组件的请求和响应格式，使用这里的后端适配方案。

## 适配器和控制器如何分工

一个新协议通常需要写两个类。下面以 `/api/sample/comments` 为例，两个文件都放在 `io.github.aaaasssddf.nightcord` 根包下对应的子包中。

1. 在 `adapter` 包实现 [`FrontendAdapter`](../../src/main/java/io/github/aaaasssddf/nightcord/adapter/FrontendAdapter.java)，声明协议标识、可访问的路径和方法，按需覆盖错误响应与登录回调。Spring 启动时会把这些 Bean 注入 [`FrontendAdapters`](../../src/main/java/io/github/aaaasssddf/nightcord/adapter/FrontendAdapters.java) 注册表。
2. 在 `controller` 包创建 `@RestController`，负责实际的 HTTP 映射、请求字段转换和响应组装。只有路由声明不会产生 HTTP 处理方法，只有控制器映射也不会自动向游客开放。

现有 [Artalk 适配器](../../src/main/java/io/github/aaaasssddf/nightcord/adapter/ArtalkAdapter.java)、[Waline 适配器](../../src/main/java/io/github/aaaasssddf/nightcord/adapter/WalineAdapter.java) 和 [Twikoo 适配器](../../src/main/java/io/github/aaaasssddf/nightcord/adapter/TwikooAdapter.java) 各自声明协议规则。对应控制器共用以下业务能力。

| 依赖 | 类型 | 控制器调用方式 |
| --- | --- | --- |
| [`CommentQueries`](../../src/main/java/io/github/aaaasssddf/nightcord/service/CommentQueries.java) | 接口 | `listApproved` 读公开评论，`counts` 查评论数，`findApproved` 查数字编号详情，`resolveParent` 将数字编号转为 UUID |
| [`CommentPublisher`](../../src/main/java/io/github/aaaasssddf/nightcord/service/CommentPublisher.java) | 接口 | `submit` 统一校验并发布，返回 `CommentView`。`create` 用于需要附件上传凭证的原生发布 |
| [`PageViewService`](../../src/main/java/io/github/aaaasssddf/nightcord/service/PageViewService.java) | 服务类 | `count`、`counts`、`siteTotal` 查询访问量，`increment` 专用于上报 |
| [`FrontendSupport`](../../src/main/java/io/github/aaaasssddf/nightcord/controller/FrontendSupport.java) | 辅助类 | 统一默认站点、链接、转义、头像、附件和部分回复结构 |
| [`AuthBadgeResolver`](../../src/main/java/io/github/aaaasssddf/nightcord/adapter/AuthBadgeResolver.java) | 可选接口 | 组件需要展示认证标识时，注入 `badges`，调用 `comment.authProvider(badges)` |

先记录目标组件的实际网络请求，至少覆盖初始化、空列表、发评、回复、分页、报错和登录过期。按最接近的现有协议选择参考实现。

| 现有实现 | 如何识别站点与文章 | 评论 ID、回复和分页 |
| --- | --- | --- |
| [Artalk](../../src/main/java/io/github/aaaasssddf/nightcord/controller/ArtalkController.java) | `/api/v2/comments`，`site_name`、`page_key` | 数字 `publicId`，`rid` 是直接父编号，0 表示无父评论。支持偏移量和 `flat_mode` |
| [Waline](../../src/main/java/io/github/aaaasssddf/nightcord/controller/WalineController.java) | `/waline/{site}/api/comment` 或 `/api/comment`，读取 `path`，发布用 `url` | UUID，`pid` 是直接父评论，`rid` 是根评论。按主评论分页，子项放在 `children` |
| [Twikoo](../../src/main/java/io/github/aaaasssddf/nightcord/controller/TwikooController.java) | `POST /api/twikoo/{site}`，由 `event` 分发，文章用 `url` | UUID，按 `before` 时间游标查询，子项放在 `replies`。提交的 HTML 先提取为文本 |

## 第一步　注册前端适配器

在 [`adapter`](../../src/main/java/io/github/aaaasssddf/nightcord/adapter) 下新建 `SampleAdapter.java`。示例同时允许游客查询和发布。将路径定义为常量，供控制器复用。`sample-comments` 标识评论前端，与 GitHub 等登录渠道的注册 ID 相互独立。

```java
package io.github.aaaasssddf.nightcord.adapter;

import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class SampleAdapter implements FrontendAdapter {
    public static final String COMMENTS = "/api/sample/comments";

    @Override public String id() { return "sample-comments"; }
    @Override public List<String> publicReads() { return List.of(COMMENTS); }
    @Override public List<String> publicWrites() { return List.of(COMMENTS); }

    @Override
    public ResponseEntity<?> invalidRequest(String message) {
        return ResponseEntity.badRequest().body(Map.of("error", message));
    }

    @Override
    public String expiredSession(boolean read) {
        return "{\"error\":\"登录已失效，请重新登录\"}";
    }
}
```

### 路由和权限

[`SecurityConfig`](../../src/main/java/io/github/aaaasssddf/nightcord/config/SecurityConfig.java) 使用注册表的 `paths()` 配置跨域路径，按 HTTP 方法和路径执行 `requiresAccount()` 与 `permitsGuest()` 检查。示例无需改动安全配置。浏览器跨域调用前还要设置 `NIGHTCORD_ALLOWED_ORIGINS`，只允许受信任的博客来源。

| 适配器方法 | 适用情况 |
| --- | --- |
| `publicReads()`、`publicWrites()` | 公开查询使用 GET 和 HEAD，公开写入使用 POST |
| `accountReads()`、`accountWrites()` | 要求 `ACCOUNT` 权限的 GET 和 POST。若要限制为登录后发布，把路径从 `publicWrites()` 移到 `accountWrites()` |
| `publicResources()` | 允许匿名加载的脚本、登录页等资源，保留原生 401 响应 |
| `extraHeaders()` | 需要额外跨域请求头时声明。注册表会将这些头加入共用的跨域配置 |
| `csrfExemptions()` | `/api/**` 已有例外。其他路径仅在确认采用无状态认证后按需列出，必须是本协议已声明的写路径 |
| `anonymousConfigReads()` | 只允许列出本协议的公开 GET 配置路径，用于携带旧令牌时仍能初始化插件 |
| `bearerChallenges()` | 额外指定需要 Bearer 质询的路径，声明质询不会授予访问权限 |

使用唯一的非空 `id()`，保留 `native` 给原生协议。同一 HTTP 方法和相同路径重复注册会导致启动失败。不要占用管理、账号或 OAuth 路径。若两种协议的 URL 有冲突，优先用组件的服务地址配置增加独立前缀。

## 第二步　实现列表查询和发布

假设新组件使用 `/api/sample/comments`，按单条评论分页，用 UUID 表示评论关系。在 [`controller`](../../src/main/java/io/github/aaaasssddf/nightcord/controller) 下新增 `SampleController.java`。此例返回平铺列表和当前浏览量。附件按整页查询，评论正文先转义再组合展示。

```java
package io.github.aaaasssddf.nightcord.controller;

import io.github.aaaasssddf.nightcord.adapter.AuthBadgeResolver;
import io.github.aaaasssddf.nightcord.adapter.SampleAdapter;
import io.github.aaaasssddf.nightcord.dto.CommentCreateRequest;
import io.github.aaaasssddf.nightcord.dto.CommentView;
import io.github.aaaasssddf.nightcord.dto.CommentWindow;
import io.github.aaaasssddf.nightcord.entity.AuthBadge;
import io.github.aaaasssddf.nightcord.service.CommentPublisher;
import io.github.aaaasssddf.nightcord.service.CommentQueries;
import io.github.aaaasssddf.nightcord.service.PageViewService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@FrontendProtocol
@RequestMapping(SampleAdapter.COMMENTS)
public class SampleController {
    private final CommentQueries comments;
    private final CommentPublisher publisher;
    private final PageViewService views;
    private final FrontendSupport frontend;
    private final AuthBadgeResolver badges;

    public SampleController(CommentQueries comments, CommentPublisher publisher,
                            PageViewService views, FrontendSupport frontend, AuthBadgeResolver badges) {
        this.comments = comments;
        this.publisher = publisher;
        this.views = views;
        this.frontend = frontend;
        this.badges = badges;
    }

    public record Submission(String site, String path, String nick, String text,
                             String parentId, String rootId) {}
    public record Item(String id, String parentId, String rootId, String author,
                       String html, boolean pending, AuthBadge badge) {}
    public record Page(List<Item> items, long count, boolean more, long pv) {}

    @GetMapping
    public Page list(@RequestParam(required = false) String site, @RequestParam String path,
                     @RequestParam(defaultValue = "0") long offset,
                     @RequestParam(defaultValue = "20") int limit) {
        String key = frontend.site(site);
        var window = new CommentWindow(offset, limit, true, false, null);
        var page = comments.listApproved(key, path, window);
        var media = frontend.media(page.comments());
        var items = page.comments().stream()
                .map(c -> render(c, media.getOrDefault(c.id(), FrontendSupport.Media.EMPTY)))
                .toList();
        return new Page(items, page.count(), page.more(), views.count(key, path));
    }

    @PostMapping
    public Item submit(@RequestBody Submission body) {
        var request = new CommentCreateRequest(body.nick(), null, null, body.text(), body.parentId());
        var saved = publisher.submit(frontend.site(body.site()), body.path(), request, body.rootId());
        return render(saved, FrontendSupport.Media.EMPTY);
    }

    private Item render(CommentView c, FrontendSupport.Media media) {
        return new Item(c.id(), c.parentId(), c.rootId(), c.nickname(),
                FrontendSupport.html(c) + media.html(), c.pending(), c.authProvider(badges));
    }
}
```

## 第三步　验证发布和审核

启动配置了 SQLite 的开发实例，另开 PowerShell 执行以下命令。

```powershell
$base = 'http://127.0.0.1:8080'
$body = @{ site='Twilight'; path='/sample/'; nick='小叶'; text='第一条评论' } | ConvertTo-Json
$item = Invoke-RestMethod -Method Post -Uri "$base/api/sample/comments" -Body $body -ContentType 'application/json; charset=utf-8'
$item
Invoke-RestMethod "$base/api/sample/comments?site=Twilight&path=%2Fsample%2F"
curl.exe -u admin -X PATCH "$base/api/admin/comments/$($item.id)/approve"
Invoke-RestMethod "$base/api/sample/comments?site=Twilight&path=%2Fsample%2F"
Invoke-RestMethod "$base/api/comment?path=%2Fsample%2F"
```

在空库、默认站点 `Twilight` 下，发布返回 `pending=true`，第一次列表的 `count` 为 0。按提示输入管理员密码审核通过后，示例和 Waline 都应能读到这条评论。两次列表查询都不应增加 PV。

## 适配真实协议时的关键差异

1. **站点和文章**。`frontend.site` 在站点为空时使用默认值。发布、评论计数与浏览量要使用同一对站点及文章标识。`/Post`、`/post`、`/post/` 分属不同文章。文章标识可能含斜杠，适合放在查询参数或请求体。
2. **分页和回复**。[`CommentWindow`](../../src/main/java/io/github/aaaasssddf/nightcord/dto/CommentWindow.java) 的前五个参数依次为偏移量、条数、是否平铺、是否升序、时间边界。每页 1 至 100 条。`flat=false` 时按主评论分页，`rootsCount` 用于计算主评论页数，`count` 包含可见回复。`FrontendSupport.threads` 把同根回复平铺到根下，无法生成任意深度的嵌套树。时间游标使用 `CommentWindow.cursor(limit, before)`，留意置顶项和相同毫秒的记录。
3. **父子关系**。`CommentCreateRequest.parentId` 传直接父评论 UUID，`submit` 最后一个参数传客户端声明的根 UUID，协议不提供时传 `null`。数字父编号用 `comments.resolveParent` 转换。让 [发布服务](../../src/main/java/io/github/aaaasssddf/nightcord/service/CommentPublishingService.java) 验证同一篇文章、祖先可见性、回复深度和根归属。
4. **作者和附件**。[作者解析器](../../src/main/java/io/github/aaaasssddf/nightcord/service/CurrentCommentAuthorResolver.java) 会先用当前会话覆盖客户端身份信息，再校验发布请求。不要提前强制已登录用户填写游客昵称。`submit` 不签发上传凭证。若客户端需要上传，设计独立的响应映射，参考 [`create` 与上传流程](../management.md#给一条评论添加附件)。上传凭证仅在创建时返回给发布者。
5. **展示和隐私**。用专门的响应 DTO 映射 [`CommentView`](../../src/main/java/io/github/aaaasssddf/nightcord/dto/CommentView.java)。HTML 使用 `FrontendSupport.html` 转义正文，昵称按纯文本渲染。链接用 `FrontendSupport.link`，头像用 `frontend.avatar`。`c.authProvider(badges)` 返回公开的认证标识，导入记录显示为未知。避免暴露邮箱、外部身份、令牌和存储路径。
6. **计数**。评论数用 `comments.counts`，浏览量用 `views.counts`。批量查询每次 1 至 100 个文章标识。返回值按文章去重，需要位置对应的协议应按原请求数组重建结果。只在收到访问上报事件时调用 `views.increment`。避免列表刷新、翻页和前端自带统计重复计数。

## 错误与失效会话

在需要定制参数错误的控制器上添加 [`@FrontendProtocol`](../../src/main/java/io/github/aaaasssddf/nightcord/controller/FrontendProtocol.java)。[`FrontendErrors`](../../src/main/java/io/github/aaaasssddf/nightcord/controller/FrontendErrors.java) 根据当前请求定位适配器，将参数缺失、无效 JSON 和评论校验等错误交给 `invalidRequest(message)`。例如请求 `GET /api/sample/comments` 未提供 `path` 时，示例返回 HTTP 400 和 `error` 字段。希望沿用 [`ApiExceptionHandler`](../../src/main/java/io/github/aaaasssddf/nightcord/controller/ApiExceptionHandler.java) 时可以省略该注解。

[`BearerAuthenticationFilter`](../../src/main/java/io/github/aaaasssddf/nightcord/filter/BearerAuthenticationFilter.java) 在 MVC 之前拦截失效的 Bearer 会话。适配器覆盖 `expiredSession(boolean read)` 返回 JSON 字符串，过滤器统一设置 HTTP 401 和 Bearer 质询头。仅 GET 时 `read` 为真。带有失效令牌的发评必须失败，不能自动当作游客重发。

## 接入登录

- 能控制前端代码时，读取 `GET /api/auth/providers`，在渠道的 `loginUrl` 后加上 URL 编码的 `origin` 打开弹窗。默认成功消息是 `{type: 'nightcord:login', token}`。参照[演示页](../demo/index.html)核对消息来源、弹窗引用和消息类型，随后用 `Authorization: Bearer <本站令牌>` 调用接口。有关消息来源的检查见 [MDN 的 postMessage 说明](https://developer.mozilla.org/en-US/docs/Web/API/Window/postMessage)。
- 原版组件若要求特殊消息协议，在授权开始时附加 `client=<适配器标识>`，例如 `client=sample-comments`。在适配器覆盖 `loginCallback(SessionService.Login login, String origin, ObjectMapper json)` 并返回脚本正文。可参考 [Artalk 的消息握手](../../src/main/java/io/github/aaaasssddf/nightcord/adapter/ArtalkAdapter.java) 和 [Waline 的用户信息回调](../../src/main/java/io/github/aaaasssddf/nightcord/adapter/WalineAdapter.java)。示例保留默认回调。
- [`ExternalLoginFlow`](../../src/main/java/io/github/aaaasssddf/nightcord/filter/ExternalLoginFlow.java) 从注册表选择协议，在发起授权时绑定来源与适配器标识。回调 URL 上的参数不能覆盖它们。缺省或未知客户端使用原生回调。保持来源白名单校验，只向已校验的目标来源发送本站会话。处理用户昵称等字段时，参考 Waline 的 JSON 序列化和内联脚本转义，不能把平台访问令牌传到浏览器。
- 新增一种评论前端无需复制各家社交登录代码。若需要新的身份提供方，再按[登录扩展指南](oauth.md)接入。

## 回归验证

```powershell
.\mvnw.cmd "-Dtest=FrontendAdaptersTest,FrontendApiTest,CommentIdentityTest,PageViewApiTest,AttachmentTest,ExternalLoginFlowTest" test
```

参考 [`FrontendAdaptersTest`](../../src/test/java/io/github/aaaasssddf/nightcord/adapter/FrontendAdaptersTest.java) 验证新协议的路由注册、额外请求头、账号权限、错误格式和登录回调。测试中的适配器仅在测试上下文注册。为自己的协议新增测试时，至少检查公开 GET 与 HEAD、受保护 POST、跨域预检、非法令牌 401 和格式错误的 JSON。

以 [`FrontendApiTest`](../../src/test/java/io/github/aaaasssddf/nightcord/controller/FrontendApiTest.java) 为基础补充跨组件测试，覆盖新端发评后原端可读、待审内容隐藏、跨站或跨文章回复失败、分页和计数、HTML 转义、重复读取不增加 PV。最后在隔离的演示页加载目标组件的真实版本，验证首次加载、发表、回复、退出和错误提示。
