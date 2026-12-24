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

| 配置 | 服务端环境变量 | 回调路径 |
| --- | --- | --- |
| [github](../src/main/resources/application-github.yml) · OAuth 2.0 | `GITHUB_CLIENT_ID`、`GITHUB_CLIENT_SECRET` | `/login/oauth2/code/github` |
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

按 [README](../README.md#切换三个原版组件) 启动演示页。展开「评论身份」，选择 GitHub 并在弹窗授权。看到已登录昵称后，展开「用 Nightcord 发布评论」发评。退出后可以继续用游客昵称发评。演示页只在当前页面内存中保存令牌，刷新或切换组件后需重新登录。三个原版组件自带的表单仍以游客身份发评。

通用 OIDC 使用平台公布的 HTTPS 签发方地址，服务端通过发现文档获取端点。新接入普通 OAuth 平台时，配置 `spring.security.oauth2.client` 的注册信息、授权端点、令牌端点和用户资料端点。用 `user-name-attribute` 指向平台稳定的用户 ID，例如 GitHub 的数字 `id`。请保持注册 ID 稳定，也不要将它重新分配给其他平台。

大部分平台可以共用默认实现。若某个平台需要单独提取身份，新增实现 `OAuthProvider` 或 `OidcProvider` 的 Spring 组件，在 `supports` 中匹配其注册 ID，并用 `@Order(0)` 让它优先于通用实现。`AuthService` 在对应协议内选择第一个匹配的实现，身份验证失败会终止登录。

## 浏览器登录流程

1. 公开接口 `GET /api/auth/providers` 返回已配置的渠道列表。每项有 `id`、`name`、`protocol`（`OAuth2` 或 `OIDC`）和 `loginUrl`。空数组表示只开放游客评论。
2. 用户点击后，用弹窗打开后端地址加 `loginUrl`，附带 `?origin=` 和经过 URL 编码的 `location.origin`。服务端校验来源白名单。平台回调地址始终使用上表中的固定路径。
3. Spring Security 使用授权码流程、PKCE 和 `state`。OIDC 还校验 ID Token 签名、签发方、受众、有效期和 `nonce`。浏览器需保留往返期间的临时会话 Cookie。多实例部署应让发起请求和回调到达同一实例，或使用共享的临时会话。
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
