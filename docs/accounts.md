# Nightcord 评论身份与登录

Nightcord 支持 OAuth 2.0、OpenID Connect（OIDC）和游客三种评论身份。默认只启用游客。本站保存评论作者资料、角色、外部身份关联和会话，登录凭据由外部平台管理。

| 方式 | 默认实现 | 如何识别作者 |
| --- | --- | --- |
| OAuth 2.0 | `DefaultOAuthProvider` | 授权后由服务端调用用户资料接口，使用渠道注册 ID 和平台的稳定用户 ID |
| OIDC | `DefaultOidcProvider` | 从经过验证的 ID Token 读取签发方 `iss` 和用户标识 `sub` |
| 游客 | `AnonymousGuestProvider` | 只记录本次评论的昵称等信息，不建立用户或会话 |

三个接口都直接继承 `AuthProvider`。具体关系见 [认证接口类图](../中期展示说明.md#认证接口如何分层)。

## 启用外部登录

从下表选择渠道，将对应的 Spring 配置与一个数据库配置一起启用。可以同时使用多个渠道，例如 `sqlite,github,google`。在各平台登记**后端的公开地址加回调路径**。客户端密钥只放在后端。

使用 Docker 时，下面的变量都可以在[启动容器时传入](docker.md)。镜像不包含宿主机的 `config/application.properties`。

| 配置 | 服务端环境变量 | 回调路径 |
| --- | --- | --- |
| [github](../src/main/resources/application-github.yml) · OAuth 2.0 | `GITHUB_CLIENT_ID`、`GITHUB_CLIENT_SECRET` | `/login/oauth2/code/github` |
| [qq](../src/main/resources/application-qq.yml) · QQ 互联 OAuth 2.0 | `QQ_APP_ID`、`QQ_APP_KEY` | `/login/oauth2/code/qq` |
| [google](../src/main/resources/application-google.yml) · OIDC | `GOOGLE_CLIENT_ID`、`GOOGLE_CLIENT_SECRET` | `/login/oauth2/code/google` |
| [oidc](../src/main/resources/application-oidc.yml) · 通用 OIDC | `OIDC_ISSUER_URI`、`OIDC_CLIENT_ID`、`OIDC_CLIENT_SECRET`，可选 `OIDC_CLIENT_NAME` | `/login/oauth2/code/oidc` |

以本地 GitHub 登录为例，在 GitHub OAuth App 中登记 `http://127.0.0.1:8080/login/oauth2/code/github`。使用 PowerShell 7 从项目根目录启动后端。

```powershell
$env:SPRING_PROFILES_ACTIVE = 'sqlite,github'
$env:SERVER_ADDRESS = '127.0.0.1'
$env:NIGHTCORD_ALLOWED_ORIGINS = 'http://127.0.0.1:18089'
$env:GITHUB_CLIENT_ID = Read-Host 'GitHub Client ID'
$env:GITHUB_CLIENT_SECRET = Read-Host 'GitHub Client Secret' -MaskInput
.\mvnw.cmd spring-boot:run
```

在 IDEA 中运行时，可在运行配置的「环境变量」中添加 `SPRING_PROFILES_ACTIVE=sqlite,github`。也可以在项目根目录的 `config/application.properties` 中设置 `spring.profiles.default=sqlite,github` 及对应的 `GITHUB_CLIENT_ID`、`GITHUB_CLIENT_SECRET`。从项目根目录启动时，未指定活动配置的实例会使用这组默认值。该文件由 Git 忽略，不打入 JAR。请保留 `src/main/resources/application-github.yml` 中的变量占位符。

按 [README](../README.md#切换三个原版组件) 启动演示页。展开「评论身份」，选择 GitHub 并在弹窗授权。看到已登录昵称后，展开「用 Nightcord 发布评论」发评。此表单只在当前页面内存中保存令牌，刷新或切换组件后需重新登录。Artalk 和 Waline 评论框有独立的登录入口，Twikoo 自带的表单仍以游客身份发评。

通用 OIDC 使用平台公布的 HTTPS 签发方地址，服务端通过发现文档获取端点。新接入普通 OAuth 平台时，配置 `spring.security.oauth2.client` 的注册信息、授权端点、令牌端点和用户资料端点。用 `user-name-attribute` 指向平台稳定的用户 ID，例如 GitHub 的数字 `id`。请保持注册 ID 稳定，也不要将它重新分配给其他平台。

大部分平台可以共用默认实现。若某个平台需要单独提取身份，新增实现 `OAuthProvider` 或 `OidcProvider` 的 Spring 组件，在 `supports` 中匹配其注册 ID，并用 `@Order(0)` 让它优先于通用实现。`AuthService` 在对应协议内选择第一个匹配的实现，身份验证失败会终止登录。

## QQ 互联网站登录

1. 在 [QQ 互联](https://connect.qq.com/manage.html#/) 创建网站应用，按[网站审核规范](https://wiki.connect.qq.com/网站审核规范/)准备已备案的网站和回调域名。回调地址需使用可从公网访问的域名，不带端口号。例如后端为 `https://comments.example.org`，则登记 `https://comments.example.org/login/oauth2/code/qq`。域名和路径需符合[回调地址规则](https://wiki.connect.qq.com/回调地址常见问题及修改方法/)。
2. 在服务端提供应用的 App ID 和 App Key，启用 `qq`。下面是项目根目录 `config/application.properties` 的示例，保留你已有的 GitHub 凭据和数据库配置。若已有 `spring.profiles.default`，直接修改该行。显式设置的 `SPRING_PROFILES_ACTIVE` 优先级更高，也需包含 `qq`。

```properties
spring.profiles.default=sqlite,github,qq
QQ_APP_ID=<App ID>
QQ_APP_KEY=<App Key>
NIGHTCORD_LOGIN_BASE=https://comments.example.org
NIGHTCORD_ALLOWED_ORIGINS=https://blog.example.org
```

3. 将博客的 Artalk `server` 指向同一个公开后端地址，重启 Nightcord 并刷新博客。点击「登录」后选择「QQ登录」。`NIGHTCORD_LOGIN_BASE` 会影响所有登录渠道，切换域名时同步更新 GitHub 等平台的回调地址。

后端按 QQ 文档在服务端[换取令牌](https://wiki.connect.qq.com/使用authorization_code获取access_token/)，再[校验应用和 OpenID](https://wiki.connect.qq.com/获取用户openid_oauth2-0/)，最后[读取昵称](https://wiki.connect.qq.com/get_user_info/)。账号按 App ID 和 OpenID 识别，修改昵称不影响账号归属。不要让代理或 HTTP 调试工具记录发往 QQ 的完整请求地址，其中可能包含密钥或令牌。

## Artalk 评论框登录

使用 Volantis 内置的 Artalk 2.11.0 时，保留现有的 `server`、`site` 和 `pageKey` 配置即可。以本地 Hexo 为例，将上例的 `NIGHTCORD_ALLOWED_ORIGINS` 改为 `http://127.0.0.1:4000,http://localhost:4000`，让 Artalk 的 `server` 指向 `http://127.0.0.1:8080`。回调路径仍按上表配置，博客无需保存平台密钥。即使前后端同源，也需要将该来源加入白名单。

配置渠道后，刷新文章页，点击评论框中的登录按钮，选择平台并完成授权，确认昵称后再发送评论。选择「跳过验证」可直接填写游客昵称。没有配置渠道时，默认显示游客表单。

评论作者和登录用户的昵称旁显示认证方式图标，悬停可查看说明。服务端根据账号的外部身份记录返回 `auth_provider`。GitHub、Google 和 QQ 显示平台标志，其他 OAuth 2.0 账号显示钥匙，其他 OIDC 账号显示身份卡，游客显示人形轮廓。导入评论或无法确认来源的账号不显示图标。图标只表示登录方式，与管理员权限、邮箱验证无关。

QQ 登录入口使用[腾讯官方小图标](../src/main/resources/static/artalk/icons/qq-login.NOTICE.txt)，昵称旁的单色 QQ 图标来自 [Font Awesome Free 6.7.2](../src/main/resources/static/artalk/icons/fontawesome-qq.LICENSE.txt)。其余图标来自 [Bootstrap Icons 1.13.1](https://icons.getbootstrap.com/)，随服务端一起提供，附有[许可文件](../src/main/resources/static/artalk/icons/bootstrap-icons.LICENSE.txt)。

| 请求 | 作用 |
| --- | --- |
| `GET /api/v2/conf` | 通过 `frontend_conf.pluginURLs` 按需加载官方登录插件与 Nightcord 会话脚本 |
| `GET /api/v2/conf/auth/providers` | 列出已启用的 OAuth、OIDC 渠道与游客入口 |
| `GET /api/v2/user`、`GET /api/v2/user/status` | 读取本人资料或登录状态 |
| `POST /api/v2/user` | 修改本人的昵称和主页，邮箱由登录平台提供 |
| `GET /api/v2/auth/merge` | 返回 `need_merge: false`，不按昵称或邮箱认领历史评论 |
| `POST /api/v2/auth/logout` | 撤销当前会话，成功返回 204 |

登录地址中的 `client=artalk` 让后端使用官方插件的弹窗协议。授权成功后，弹窗核对发起页面和来源，收到 `ATK_LOGIN` 才会发送带 Nightcord 令牌的 `ATK_AUTH_CALLBACK`。Artalk 将会话保存在博客的本地存储中，刷新后仍可使用。退出时会话脚本请求服务端撤销令牌。会话过期时只自动重试读取操作，发评需要用户重新确认。

后端随包提供[官方插件](https://www.npmjs.com/package/@artalk/plugin-auth/v/0.0.4)的 `dist/artalk-plugin-auth.iife.js` 和[原包许可文件](../src/main/resources/static/artalk/artalk-plugin-auth-0.0.4.LICENSE.txt)。[上游源码](https://github.com/ArtalkJS/Artalk/tree/master/ui/plugin-auth)位于 Artalk 的 `ui/plugin-auth` 目录。[会话脚本](../src/main/resources/static/artalk/nightcord-session.js)独立维护。使用内容安全策略的博客需允许从评论后端加载脚本，且只能使用可信的评论后端。

## Waline 评论框登录

直接填写昵称并提交即可作为游客发评。点击「登录」才会打开平台选择窗口。选择「返回评论」保留草稿，登录成功后会显示头像和昵称。退出时撤销本站会话。

仅开放游客可设置 `login: 'disable'`。启用外部渠道后，将博客来源加入白名单，在 Waline 3.18.0 配置中设置 `login: 'enable'`，并在博客中加载下面的脚本。将 `data-site` 换成 `serverURL` 末尾的站点名，例如 `/waline/Hexo` 对应 `Hexo`。使用根地址时省略此属性。

```html
<script defer src="https://comments.example.org/waline/session.js" data-site="Hexo"></script>
```

桌面端使用原生登录窗口，请保留跨站请求的来源信息。Nightcord 在 `/waline/{site}/ui/login` 或 `/ui/login` 列出已配置渠道。授权完成后，窗口向白名单中的博客发送 Waline 的 `userInfo` 消息。脚本让手机也使用弹窗，并关闭原版会将令牌放入网址的资料入口。头像和昵称仅供展示。如需修改昵称可使用本站账号接口。

## 平台头像

每次登录时，后端从 [GitHub 用户资料](https://docs.github.com/en/rest/users/users#get-the-authenticated-user)读取 `avatar_url`，或从 [QQ 用户资料](https://wiki.connect.qq.com/get_user_info/)优先读取 `figureurl_qq_2`（100 像素），再尝试 `figureurl_qq_1`（40 像素）。已登录的老用户下次登录后才会同步。同步不修改本站昵称、邮箱和主页。

Nightcord 只从支持的平台图片域名通过 HTTPS 获取头像，不跟随重定向，不携带用户令牌。单张图片最多 1 MiB，宽高各不超过 2048 像素。服务端裁切、缩放为最大 128 × 128 的 PNG 并存入 `user_avatars` 表。原始图片网址可能含 OpenID，不会交给评论前端。图片变化时分配新的随机地址，既有评论随账号更新。同步失败时保留上次的头像。没有头像的用户及未关联账号的导入评论沿用客户端默认显示。

原生用户和评论资料通过 `avatarUrl` 提供后端相对路径。Artalk 通过 `avatar_url`，Waline 和 Twikoo 通过 `avatar` 获取完整地址。平台头像通过公开的 `GET /api/avatars/{uuid}` 读取，缓存一天。启用了内容安全策略的博客应允许从评论服务加载图片。

## 游客头像

在 Artalk 评论框中选择「跳过验证」，点击昵称旁的「头像」，选择不超过 5 MiB 的 JPG、PNG 或 WebP 图片。只开放游客评论时可以直接选图。浏览器居中裁切后显示预览，点击预览可更换，点击「×」移除。当前页面的后续评论和回复会沿用所选图片，刷新页面或登录账号后清空选择。预览使用本地生成的 `data:` 图片。

仅在发送评论时上传缩略图。Artalk 新建评论接口接受可选的 `guest_avatar`，原生接口使用 `guestAvatar`。字段格式为 `data:image/png;base64,...` 或 `data:image/jpeg;base64,...`，解码后最多 96 KiB，宽高各不超过 512 像素。服务端验证格式和尺寸，重新编码为最大 128 × 128 的 PNG，与评论一起写入数据库。已登录的请求忽略此字段。

每条评论独立保存头像，无需创建游客账号，相同昵称或邮箱不会关联历史头像。待审期间，发布者在当前页面查看本地预览，管理员使用 `GET /api/admin/comments/{id}/avatar` 预览。评论及全部上级评论通过审核后，`GET /api/avatars/{评论 UUID}` 才返回图片，禁止缓存。隐藏评论或任意上级后，公开地址返回 404。

## 原生浏览器登录流程

1. 公开接口 `GET /api/auth/providers` 返回已配置的渠道列表。每项有 `id`、`name`、`protocol`（`OAuth2` 或 `OIDC`）和 `loginUrl`。空数组表示只开放游客评论。
2. 用户点击后，用弹窗打开后端地址加 `loginUrl`，附带 `?origin=` 和经过 URL 编码的 `location.origin`。服务端校验来源白名单。平台回调地址始终使用上表中的固定路径。
3. Spring Security 使用授权码流程并校验 `state`。QQ 互联文档未列出 PKCE 参数，其他渠道启用 PKCE。OIDC 还校验 ID Token 签名、签发方、受众、有效期和 `nonce`。浏览器需保留往返期间的临时会话 Cookie。多实例部署应让发起请求和回调到达同一实例，或使用共享的临时会话。
4. 后端完成认证后向授权发起页的指定来源发送 `postMessage({type: "nightcord:login", token}, origin)` 并关闭弹窗。令牌属于 Nightcord，不放入 URL。平台的访问令牌不发给评论页。
5. 评论页检查消息的 `event.origin` 等于后端来源、`event.source` 等于当前弹窗，并校验消息类型和令牌。调用 `GET /api/auth/me` 确认身份后再显示登录状态。完整示例见 [演示页代码](demo/index.html)。

## 评论与会话 API

登录后使用 `Authorization: Bearer <token>`。原生、Artalk、Waline 和 Twikoo 四种发评接口共用身份解析。登录评论以服务端资料署名，客户端提交的昵称和邮箱不能替换作者。未携带令牌时可以用游客昵称评论。失效的令牌返回 401，不会悄悄改用游客身份。

| 请求 | 作用 |
| --- | --- |
| `GET /api/auth/me` | 查询当前作者资料和角色 |
| `PUT /api/auth/me` | 提交 `{"nickname":"小叶","website":"https://example.org"}`，昵称必填，最多 100 字符。主页仅限 HTTP 或 HTTPS，最多 2048 字符，省略或留空可清除 |
| `POST /api/auth/logout` | 撤销当前 Nightcord 会话，返回 204 |
| `POST /api/auth/logout-all` | 撤销本人的全部 Nightcord 会话，返回 204 |

首次外部登录时建立作者资料，后续登录按外部身份查找。昵称和主页的修改仅影响之后的评论。附件继续使用单条评论的 `X-Upload-Token`，详见 [管理和附件 API](management.md)。

## 管理和旧库升级

一个实例中的所有站点共用作者和角色。首次登录的用户都是 `USER`。运维人员可使用独立配置的 HTTP Basic 管理员访问管理端，已授予 `ADMIN` 的外部用户也可携带 Bearer 令牌调用管理 API。

| 管理请求 | 作用 |
| --- | --- |
| `GET /api/admin/users?page=1&limit=20` | 分页查询用户 |
| `PATCH /api/admin/users/{id}` | 提交 `{"role":"ADMIN"}` 授权，`{"role":"USER"}` 取消授权，或 `{"enabled":false}` 禁用。使用外部身份的管理员不能修改自己的权限 |
| `DELETE /api/admin/users/{id}/sessions` | 强制撤销指定用户的全部会话 |

变更权限或启用状态会撤销该用户全部会话。禁用后登录返回 403，既有评论保留。

升级前先备份数据库。SQLite 在启动时自动初始化。MySQL 和 PostgreSQL 首次升级时设置 `DB_INIT_MODE=always`，升级成功后可恢复为 `never`。升级保留原有用户 ID、评论归属和角色记录，允许不同作者使用相同邮箱。新库不创建 `user_credentials`，旧库中的该表原样保留，应用不再读取密码凭据。

旧的本地注册、密码登录和改密接口已移除，原本仅凭密码登录的会话失效。系统不会按邮箱自动认领旧评论、导入记录或管理员角色。原管理员改用第三方登录后，可用独立管理入口核对新用户 ID，再授予所需角色。

## 部署参数

| 环境变量 | 默认值 | 用途 |
| --- | --- | --- |
| `NIGHTCORD_ALLOWED_ORIGINS` | 空 | 允许跨域调用公开接口和接收弹窗消息的前端来源，多个来源用逗号分隔。登录时必须精确匹配协议、主机和端口，不能带路径、末尾斜杠或通配符 |
| `NIGHTCORD_LOGIN_BASE` | 从请求推导 | 反向代理后建议指定公开后端地址，例如 `https://comments.example.org`，末尾不带斜杠 |
| `NIGHTCORD_SESSION_TTL` | `7d` | 从签发开始计算的会话有效期，数据库只保存令牌摘要 |
| `NIGHTCORD_AUTH_REQUESTS_PER_MINUTE` | `30` | 每实例、每个来源地址每自然分钟可发起的外部登录次数，超限返回 429 |

公网部署使用 HTTPS。白名单中的前端可以接收登录令牌，请只添加受信任的来源。协议实现可参考 [Spring Security OAuth 2.0 登录](https://docs.spring.io/spring-security/reference/6.5/servlet/oauth2/login/core.html) 和 [MDN 的 postMessage 说明](https://developer.mozilla.org/en-US/docs/Web/API/Window/postMessage)。
