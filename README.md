# Nightcord

Nightcord 使用 Java 21、Spring Boot 和 MyBatis-Plus 实现。原生接口和三个前端适配器共用站点、文章、评论和审核数据。架构图、设计模式和演示思路见 [中期展示说明](中期展示说明.md)。

## 源码分层

[`io.github.aaaasssddf.nightcord`](src/main/java/io/github/aaaasssddf/nightcord) 按技术职责分包。评论查询、发布、管理分别通过 `CommentQueries`、`CommentPublisher`、`CommentModeration` 调用。修改审核状态或置顶规则时查看 `CommentEntity`，修改版本检查和持久化流程时查看 `CommentModerationService`。这几个对象的分工见[服务协作类图](中期展示说明.md#同一层的对象如何协作)。

用本地浏览器打开[交互式类图](docs/uml/nightcord.html)，选择「协议与平台适配」查看前端协议和登录平台的实现。搜索 `AttachmentService` 可追踪上传时的媒体检测、存储和元数据写入。切换「仅同层」或「仅跨层」可筛选关系，点击连线可查看引用位置。

静态版本有 [UML 总图](docs/uml/nightcord.svg)和[展开字段与方法的类图](docs/uml/nightcord-members.svg)。编辑 [PlantUML 源文件](docs/uml/nightcord.puml) 时，用 `$view` 选择层或包，例如 `"layer:adapter"` 或 `"pkg:storage"`，用 `$members` 控制是否展开成员。各扩展接口的用法见[适配器关系图](docs/development/README.md#适配器关系图)。

| 包 | 职责 |
| --- | --- |
| `adapter` | 注册评论前端的路由、错误响应与登录回调，根据登录平台选择图标、认证标识和头像来源 |
| `filter`、`security` | 过滤器处理请求和登录回调，认证策略解析身份，`CurrentAccount` 读取当前用户 |
| `controller` | 接收 HTTP 请求，转换前端协议和导入格式，处理异常响应 |
| `service` | 执行评论、附件、导入、用户和会话业务，划定事务边界 |
| `repository`、`repository.sql` | 前者按读写职责定义仓储接口，后者组合 MyBatis-Plus 映射操作并转换查询结果 |
| `mapper`、`storage` | Mapper 负责数据映射和自定义 SQL，部分 Mapper 直接实现仓储接口。存储策略只读写附件内容 |
| `entity`、`dto` | 定义业务实体与身份模型，以及请求、响应和查询结果 |
| `config`、`exception`、`util` | 提供应用配置、业务异常和通用工具 |

查询、发布和审核分别依赖 `CommentReadRepository`、`CommentWriteRepository` 和 `ModerationRepository`。三者目前共享一个 SQL 实现。账号管理、身份绑定和会话也分别使用独立接口。附件仓储只处理元数据，上传凭据、评论版本和文件内容各有独立接口。具体依赖见[持久层分工](中期展示说明.md#持久层分工)。

业务仓储统一通过 MyBatis-Plus 访问数据库。单表增删改查优先使用 `BaseMapper` 和类型安全的条件构造器。联表查询、联合主键、递归查询和按数据库区分的语句放在 Mapper 注解或 XML 中。旧库升级时，`CommentSchemaUpgrade` 和 `IdentitySchemaUpgrade` 仍通过 JDBC 读取表结构、检查索引并控制迁移事务。

## 二次开发

[二次开发指南](docs/development/README.md) 按扩展点说明接口分工、配置和回归测试。三个示例都可以在独立的开发副本中试用。

| 开发目标 | 接入方式 |
| --- | --- |
| [增加附件存储策略或数据库](docs/development/storage.md) | 实现 `AttachmentStorage` 并标记 `@AttachmentStorageAdapter`，按需用 `supportedTypes()` 声明可接收的类别。数据库适配另看仓储和 SQL 方言 |
| [增加 OAuth 或 OIDC 平台](docs/development/oauth.md) | 标准渠道优先添加配置。非标准 OAuth 通信用 `OAuthClientAdapter`，平台展示和头像用 `LoginPlatformAdapter` |
| [适配新的评论前端](docs/development/frontend.md) | 新建协议 Controller 和 `FrontendAdapter`，复用 `CommentQueries`、`CommentPublisher` 和访问量服务 |

## 本地运行

项目需要 JDK 21 或更高版本。以下命令从项目根目录在 PowerShell 中执行。

```powershell
.\mvnw.cmd test
$env:SERVER_ADDRESS = '127.0.0.1'
$env:NIGHTCORD_ALLOWED_ORIGINS = 'http://127.0.0.1:18089'
.\mvnw.cmd spring-boot:run
```

默认使用 SQLite，数据保存在当前运行目录的 `nightcord-dev.db`，可用 `SQLITE_PATH` 指定位置。管理员默认名为 `admin`。本地 SQLite 启动日志会给出本次运行的随机密码，也可通过 `SPRING_SECURITY_USER_PASSWORD` 指定密码。健康检查地址为 <http://127.0.0.1:8080/actuator/health>。

## Docker 运行

安装支持 Linux 容器的 Docker 和 Compose v2 后，在项目根目录执行下面的命令。镜像内使用 Java 21 构建和运行，无需在宿主机安装 JDK。

```powershell
docker compose up -d --build --wait
docker compose logs nightcord
```

打开[健康检查](http://127.0.0.1:8080/actuator/health)或[管理页](http://127.0.0.1:8080/admin/index.html)。默认仅本机访问，使用 SQLite 和游客评论。管理员为 `admin`，随机密码见启动日志。默认配置下，SQLite 和本地附件保存在同一个 Docker 数据卷中，和本地开发数据分开。

要开通 GitHub、QQ、Google 或通用 OIDC，可按 [.env.example](.env.example) 创建根目录 `.env`，也可用 `docker run -e` 传入凭证。修改后重新创建容器即可。详见 [Docker 部署与登录配置](docs/docker.md)。

## 切换三个原版组件

在另一个终端执行以下命令。Node.js 和 Python 只用于这份演示，部署后端时无需安装。

```powershell
npm.cmd ci --prefix docs/demo --ignore-scripts --registry=https://registry.npmjs.org/
python -m http.server 18089 --bind 127.0.0.1 --directory docs/demo
```

访问 [本地演示页](http://127.0.0.1:18089/)，三种组件都指向 `Twilight` 站点和 `/nightcord-demo` 文章。先用 Artalk 发一条评论，审核后切换到 Waline 回复，再次审核后在 Twikoo 查看。未审核内容可能暂时出现在提交者当前界面，刷新后的公开列表只包含已审核评论。

## 评论身份和登录

评论者可以使用 **OAuth 2.0、OpenID Connect（OIDC）或游客**。默认只启用游客评论。Nightcord 不提供本地邮箱注册、密码登录或密码重置。管理页的 HTTP Basic 凭据独立保留，供站点维护使用。

已提供 `github`、[QQ 互联](docs/accounts.md#qq-互联网站登录)（`qq`）、`google` 和 `oidc` 四份可选配置。将所需配置与数据库配置一同启用，例如 `SPRING_PROFILES_ACTIVE=sqlite,github,qq`。在服务端提供对应平台的凭据，并把回调地址登记到平台。具体步骤见 [外部登录配置](docs/accounts.md)。

演示页的「评论身份」从 `GET /api/auth/providers` 动态加载已配置的渠道。登录后用「用 Nightcord 发布评论」发评，附件可选。此表单只在页面内存中保留会话令牌，刷新或切换组件后需重新登录。

Artalk 使用[官方登录插件](docs/accounts.md#artalk-评论框登录)，Waline 使用[登录方式选择页](docs/accounts.md#waline-评论框登录)。配置外部渠道并将博客来源加入白名单后，两个评论框分别保存登录状态。Waline 也可以直接填昵称发游客评论。Twikoo 自带表单仍使用游客模式。

使用 GitHub 或 QQ 登录时，Nightcord 会[同步头像](docs/accounts.md#平台头像)。登录用户和历史评论都使用本站缓存的缩略图。更新前已登录的用户需要重新登录一次。

Artalk 游客可点击昵称旁的「头像」[选择本地图片](docs/accounts.md#游客头像)。头像随评论审核，刷新页面后需重新选择。未选择时沿用默认头像。

原生、Artalk、Waline、Twikoo 四个发布接口均接受 `Authorization: Bearer <token>`。服务端根据登录身份设置作者，忽略请求体内的身份字段。未登录时仍需填写昵称。不同渠道不会因使用相同邮箱而自动合并，旧评论和导入记录也不会按邮箱认领。参见 [认证接口类图](中期展示说明.md#认证接口如何分层)。

## 管理评论和附件

启动后使用浏览器打开 [Nightcord 管理页](http://127.0.0.1:8080/admin/index.html)。管理员可以按状态、站点或文章筛选，查看待审图片、播放音视频，执行审核、置顶和删除。右上角的“导入历史评论”先预检文件，再等待你确认写入。使用远程服务器时请启用 HTTPS。

演示页的原生表单能给同一篇文章提交图片、音频或视频。审核通过后可在三个组件中查看。上传步骤、文件目录和接口说明见 [管理和附件 API](docs/management.md)。

附件默认写入本地目录。设置 `NIGHTCORD_STORAGE_TYPE=s3` 并[配置私有存储桶](docs/management.md#附件存储配置)即可使用 S3。一次只启用一种存储策略。已有实例切换前请[按 UUID 迁移附件](docs/development/storage.md#远程存储与迁移)。评论、附件元数据和头像仍保存在数据库中。

### 命令行审核

这里使用配置管理员的 HTTP Basic 凭据。另开终端执行第一条命令查看待审核内容，确认要通过哪条后，将第二条命令中的 UUID 替换成相应记录的 `id`。curl 会提示输入密码。

```powershell
curl.exe -u admin "http://127.0.0.1:8080/api/admin/comments?page=1&limit=20"
curl.exe -u admin -X PATCH "http://127.0.0.1:8080/api/admin/comments/UUID/approve"
```

管理接口使用内部 UUID。Artalk 展示的数字编号不能直接用于审核。请勿把管理员密码写入博客脚本。

### 迁移历史评论

管理员可向 `POST /api/admin/imports/comments` 提交 Nightcord、Artalk、Waline 或 Twikoo 格式的 JSON 记录。直接调用时先设 `dryRun: true`。以站点、来源和原始 ID 判重，支持乱序回复和分批重试。详见 [导入示例及字段约定](docs/import.md)。旧站附件需另行迁移。

## 接入已有博客

在现有前端初始化配置中替换服务地址和文章标识。示例里的 `base` 表示 Nightcord 的服务地址，例如 `https://comments.example.org`。在博客模板里给每篇文章分配一次固定的 `commentId`，以后修改标题或路径时保留该值。

| 已验证前端 | 组件配置 | 后端入口 |
| --- | --- | --- |
| [Artalk 2.11.0](https://artalk.js.org/guide/frontend/config.html) | `server: base, site: 'Twilight', pageKey: commentId` | 登录渠道、用户资料、退出、评论列表、发布、详情与计数 |
| [Waline 3.18.0](https://waline.js.org/reference/client/props.html) | `serverURL: base + '/waline/Twilight', path: commentId`，社交登录按[接入说明](docs/accounts.md#waline-评论框登录)启用 | `/waline/{site}/api/comment`、`/waline/{site}/ui/login` |
| [Twikoo 1.6.44](https://twikoo.js.org/frontend.html) | `envId: base + '/api/twikoo/Twilight', path: commentId` | `POST /api/twikoo/{site}` |

- Waline 也可将 `serverURL` 设为 `base`，使用 `/api/comment`。Twikoo 可用 `base + '/api/twikoo'`。省略站点时默认取 `NIGHTCORD_DEFAULT_SITE`，初始值为 `Twilight`。
- 跨域时将 `NIGHTCORD_ALLOWED_ORIGINS` 设为博客来源，多个来源用逗号分隔，含协议和端口，不带路径。默认不开放跨域，管理接口不在该名单内。
- 原生接口支持 `GET`、`POST /api/sites/{siteKey}/pages/{articleId}/comments`。含斜杠的文章标识请使用 `/api/sites/{siteKey}/comments?articleId=%2Fposts%2Fexample`。
- 兼容接口支持匿名文本评论、同文章回复、置顶、时间排序、分页和评论计数。每次可请求 1 至 100 条主评论，回复随主评论一起返回。Artalk 的 `flat_mode=true` 按单条评论分页。Twikoo 用 `before` 加载更早的评论，首页额外返回置顶项，翻页边界上同毫秒的评论一起返回。
- 只允许回复已通过审核的评论。Artalk 的 `/api/v2/user` 按 Bearer 会话返回本人资料或游客状态，通知列表暂为空。Twikoo 提交的 HTML 提取为文本，Waline 和 Twikoo 展示转义后的内容。不同客户端的富文本显示可能不同。
- 上传使用 Nightcord 原生接口。尚未实现 Twikoo 的登录界面适配、第三方组件自带的上传协议、通知投递、点赞和热度排序、RSS 或第三方管理端。接入示例见 [演示页源码](docs/demo/index.html)。

### 文章浏览量与站点总量

三个组件共用 `PageViewService`。只要站点名和文章标识相同，切换组件后就会接着计数。路径大小写和末尾斜杠需要保持一致。还没有评论的文章也能统计。

| 前端 | Volantis 的显示开关 | 上报一次浏览 | 只读查询 |
| --- | --- | --- | --- |
| Waline | `comments.waline.pageview: true` | `POST /waline/{site}/api/article`，使用 `type=time` 和 `action=inc` | 同一路径的 GET，按 `path` 顺序返回计数 |
| Artalk | `comments.artalk.visitor: true`，保留客户端默认的 `pvAdd: true` | `POST /api/v2/pages/pv` | `GET /api/v2/stats/page_pv` 或评论列表的 `page.pv` |
| Twikoo | `comments.twikoo.visitor: true` | `POST /api/twikoo/{site}` 的 `COUNTER_GET` 事件 | 使用原生 GET 接口 |

Volantis 的文章信息栏需要包含 `counter`。让当前评论组件负责上报即可，重复调用原生 POST 会多计一次。Twikoo 1.6.44 在 `localhost`、`127.0.0.1` 和 `0.0.0.0` 跳过统计，[本地演示页](docs/demo/index.html)在这些地址单独上报一次。

原生接口都返回 `{"pv":数字}`，例如文章标识为 `/posts/example/` 时可以使用以下请求。

| 请求 | 作用 |
| --- | --- |
| `GET /api/sites/Twilight/views?articleId=%2Fposts%2Fexample%2F` | 查询单篇文章，未访问过返回 0 |
| `POST /api/sites/Twilight/views?articleId=%2Fposts%2Fexample%2F` | 增加 1，返回本次累加后的值 |
| `GET /api/sites/Twilight/views` | 查询该站点所有已上报页面的浏览量之和 |

浏览量（PV）按成功上报次数累计。刷新文章会再次计数，获取评论、分页、排序和批量查询均不增加计数。未加载统计组件的页面不会自动计入站点总量。计数表只保存站点、文章标识和累计值，不区分独立访客，也不对重复上报去重。旧评论不会生成历史浏览量。

## MySQL 与 PostgreSQL

先创建空数据库 `nightcord`。MySQL 使用 8.0.17 以上版本、InnoDB 和 utf8mb4。下列命令使用 PowerShell 7，按提示分别输入数据库密码和 Nightcord 管理员密码。

```powershell
$env:SPRING_PROFILES_ACTIVE = 'mysql'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/nightcord'
$env:DB_USERNAME = 'nightcord'
$env:DB_PASSWORD = Read-Host '数据库密码' -MaskInput
$env:ADMIN_PASSWORD = Read-Host 'Nightcord 管理员密码' -MaskInput
$env:DB_INIT_MODE = 'always'
.\mvnw.cmd spring-boot:run
```

初次建表的账号需要相应权限。初始化完成后，后续启动可设 `$env:DB_INIT_MODE = 'never'`。PostgreSQL 使用 `postgres` 配置和 `jdbc:postgresql://127.0.0.1:5432/nightcord`，其余环境变量相同。两者默认关闭建表，切换数据库只改变连接目标。

旧版 Nightcord 库升级前请备份数据库和附件目录，并停止旧实例。SQLite 启动时自动初始化。已有 MySQL 或 PostgreSQL 库需要在首次启动新版应用时设 `DB_INIT_MODE=always` 并授予建表和改表权限，升级后再切回 `never`。应用会添加外部身份映射，保留已有作者 ID、评论归属和附件，将作者邮箱改为可空且不要求唯一。新库不创建密码表。旧库的历史密码记录保留在原表中，应用不再使用，旧密码会话也无法继续访问。只执行建表脚本无法升级既有的评论表。若自行改过表结构，请先在副本上检查迁移。

## 验证范围

`mvnw.cmd test` 通过内存 SQLite、独立临时目录和本机模拟授权服务测试 OAuth、OIDC、游客、权限隔离、四种发布接口、审核、分页、附件、事务、导入和旧库升级。测试不需要真实平台凭据。账号、附件和历史导入仓储分别由 `AccountRepositoryTest`、`AttachmentRepositoryTest` 和 `ImportRepositoryTest` 覆盖。
