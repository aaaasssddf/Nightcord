# Nightcord 二次开发指南

先判断新功能改变了哪一步。附件内容的保存位置、登录用户的身份判定、评论框的 HTTP 协议各有独立的扩展入口。下面的示例都在源码层接入，需要重新构建应用。仓库没有运行时加载第三方 JAR 的插件管理器。

| 想增加的能力 | 当前统一程度 | 最少要做的事 |
| --- | --- | --- |
| [新的附件存储策略](storage.md) | [`AttachmentStorage`](../../src/main/java/io/github/aaaasssddf/nightcord/storage/AttachmentStorage.java) | 实现三个读写方法，按需覆盖 [`supportedTypes()`](storage.md#声明支持的附件类别)，标注 `@AttachmentStorageAdapter(type = "…")` 并通过配置选中 |
| [新的 OAuth 或 OIDC 登录](oauth.md) | [`OAuthClientAdapter`](../../src/main/java/io/github/aaaasssddf/nightcord/security/OAuthClientAdapter.java) 适配特殊 OAuth 通信，`OAuthProvider` 和 `OidcProvider` 解析身份 | 标准渠道先加 Spring 配置。按需扩展平台通信或身份规则 |
| [新的平台标识和头像](oauth.md) | [`LoginPlatformAdapter`](../../src/main/java/io/github/aaaasssddf/nightcord/adapter/LoginPlatformAdapter.java) | 注册一个 Bean，声明展示名称、标识、图标及可选的可信头像来源 |
| [新的评论系统前端](frontend.md) | [`FrontendAdapter`](../../src/main/java/io/github/aaaasssddf/nightcord/adapter/FrontendAdapter.java) 负责协议规则，控制器负责业务请求映射 | 实现适配器声明路由，编写 Controller 和协议 DTO。按需覆盖错误响应和登录回调 |
| [新的关系数据库](storage.md#扩展关系数据库) | 按职责拆分仓储，依赖 MyBatis-Plus 和数据库方言 | 添加驱动、数据库配置、建表和升级脚本，验证方言相关 SQL |

例如，为 Waline 新增一个标准 OAuth 登录渠道，应先用登录指南配置渠道，现有选择页会读取渠道列表。要让另一个评论组件读取 Waline 已发布的评论，则从前端指南开始，沿用同一组站点和文章标识。

## 适配器关系图

```mermaid
flowchart LR
    SC[SecurityConfig] --> FR[FrontendAdapters]
    F[BearerAuthenticationFilter / ExternalLoginFlow] --> FR
    FR --> FA[FrontendAdapter]
    FA -.-> FC[ArtalkAdapter / WalineAdapter / TwikooAdapter]
    SC --> OR[OAuthClientAdapters]
    OR --> OA[OAuthClientAdapter]
    OA -.-> QQ[QqOAuthClient]
    UI[登录按钮 / 账号标识 / 头像] --> PR[LoginPlatforms]
    PR --> PA[LoginPlatformAdapter]
    PA -.-> PC[GithubPlatformAdapter / GooglePlatformAdapter / QqPlatformAdapter]
    AS[AttachmentService] --> ST[AttachmentStorage]
    ST -.-> LS[LocalAttachmentStorage]
    ST -.-> S3[S3AttachmentStorage]
```

实线表示依赖或查找，虚线从接口指向实现。前三组支持多个 Bean 同时注册，附件存储按配置选择一个。启动时会检查重复的前端 ID、相同方法与路径、OAuth 注册 ID 和平台标识。

- **存储使用策略模式**。Spring 按配置选择本地文件或 [S3 对象存储](storage.md#接入对象存储)，`AttachmentService` 只依赖接口。只要文件读写行为符合约定，上传、审核和下载接口都可以复用。
- **登录按协议选择策略**。多个渠道可以同时启用。Spring Security 负责与平台通信，`AuthService` 根据认证结果选择身份策略。排查问题时，先判断失败发生在平台通信、身份提取还是本站会话签发阶段。
- **前端使用适配器模式**。Controller 把协议数据转换成共同的查询和发布调用。`FrontendAdapter` 描述对应接口的访问规则、异常和登录回调。适配器声明须与 Controller 的路径及方法一致，声明本身不会创建 HTTP 接口。

## 迁移已有扩展

原有博客的接口路径、登录回调地址、数据库结构和本地文件布局保持兼容。已经在源码中维护自定义扩展时，按下表调整 Java 调用。

| 原有写法 | 调整方式 |
| --- | --- |
| 直接向 `SecurityConfig` 的读写数组追加前端路由，在过滤器中按路径判断协议 | 建立 `FrontendAdapter` Bean，公开路由和账号路由分开声明。专用参数错误响应在 Controller 上加 `@FrontendProtocol` |
| 按注册 ID 在安全配置中选择 OAuth 令牌交换和用户资料客户端 | 实现 `OAuthClientAdapter`，注册 ID 与配置一致。原有 `OAuthProvider` 和 `OidcProvider` 继续负责身份判断 |
| 向 `AuthBadge` 枚举增加平台，调用 `AuthBadge.fromIssuer` 或 `CommentView.authProvider()` | `AuthBadge` 已改为值对象，JSON 仍返回短代号。注入 `AuthBadgeResolver`，使用 `badgeForIssuer(issuer)` 或 `comment.authProvider(badges)` |
| 在 `AvatarUrls.sources` 增加平台分支 | 平台实现 `avatarFields()` 与 `trustedAvatar(...)`，由 `LoginPlatforms.avatarSources` 统一调用 |
| 为附件存储分别添加 `@Component` 和 `@ConditionalOnProperty` | 可以替换为 `@AttachmentStorageAdapter(type = "…")`。三个读写方法的签名保持不变，默认接收图片、音频和视频 |

## 代码放在哪里

[`NightcordApplication`](../../src/main/java/io/github/aaaasssddf/nightcord/NightcordApplication.java) 所在的根包为 `io.github.aaaasssddf.nightcord`。按现有技术分层放置类，Spring 扫描该包及其子包。示例中的包名和导入可直接对应项目结构。

| 位置 | 负责的变化 |
| --- | --- |
| [`adapter`](../../src/main/java/io/github/aaaasssddf/nightcord/adapter) | 前端协议和平台信息的适配器、注册表及认证标识解析 |
| [`controller`](../../src/main/java/io/github/aaaasssddf/nightcord/controller)、[`dto`](../../src/main/java/io/github/aaaasssddf/nightcord/dto) | 路径、参数、协议响应、错误映射和跨层数据 |
| [`security`](../../src/main/java/io/github/aaaasssddf/nightcord/security)、[`filter`](../../src/main/java/io/github/aaaasssddf/nightcord/filter)、[`config`](../../src/main/java/io/github/aaaasssddf/nightcord/config) | 身份策略、请求与回调处理、安全规则和组件注册 |
| [`service`](../../src/main/java/io/github/aaaasssddf/nightcord/service)、[`entity`](../../src/main/java/io/github/aaaasssddf/nightcord/entity) | 用例、事务、审核规则和领域对象 |
| [`storage`](../../src/main/java/io/github/aaaasssddf/nightcord/storage) | 保存、打开和删除附件内容 |
| [`repository`](../../src/main/java/io/github/aaaasssddf/nightcord/repository)、[`mapper`](../../src/main/java/io/github/aaaasssddf/nightcord/mapper) | 按职责定义数据访问接口，组织持久化实现 |
| [`src/main/resources`](../../src/main/resources) | Spring 配置、SQL、Mapper XML 和浏览器静态文件 |

用本地浏览器打开[交互式类图](../uml/nightcord.html)，搜索 `FrontendAdapter`、`OAuthClientAdapter`、`LoginPlatformAdapter` 或 `AttachmentStorage`，可同时看到实现类和调用方。要比较接口签名，可打开[成员图](../uml/nightcord-members.svg)。[总图](../uml/nightcord.svg)与交互页「导出完整 SVG」的内容相同。

## 开发与验证

1. 在项目根目录用 JDK 21 或更高版本运行 `.\mvnw.cmd test`。Linux 和 macOS 使用 `./mvnw test`。配置见 [`pom.xml`](../../pom.xml)。
2. 根据对应指南先完成最小示例，再增加目标平台需要的能力。`sharded`、`acme` 和 `/api/sample/comments` 是教程示例，当前发行代码没有注册它们。
3. 把新增测试放到 [`src/test/java`](../../src/test/java) 下对应的包中。Spring 集成测试沿用 [`test` 配置](../../src/test/resources/application-test.yml) 的内存 SQLite 和测试管理员，用临时目录隔离附件。模拟外部服务，避免使用真实密钥和生产库。
4. 运行指南中的回归测试及新增测试，最后再跑全套。检查默认 SQLite、游客发评和原有适配器仍可使用。新增公开协议时同步更新 [README](../../README.md) 和[演示页](../demo/index.html)。
5. 若新增环境变量，同步核对 [`compose.yaml`](../../compose.yaml) 的 `environment` 和 [`.env.example`](../../.env.example)。Compose 只转发列出的变量。源码变更后使用 `docker compose up -d --build --wait`，已有环境变量改值时使用 `docker compose up -d --wait`。详见 [Docker 部署](../docker.md)。

各指南末尾的 Maven 命令运行仓库已有测试。新增实现需要另写覆盖该实现的测试，尤其是远程对象存储、真实平台回调和原版评论组件的联调。
