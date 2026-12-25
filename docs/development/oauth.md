# 新增 OAuth 和 OIDC 登录渠道

[返回二次开发指南](README.md) · [已有登录渠道和回调地址](../accounts.md) · [Docker 凭证配置](../docker.md)

先确认平台的授权流程和用户标识。**能用标准授权码流程取得稳定用户 ID 时，通常只需增加一份配置。** 若只想让另一个评论框使用已有 GitHub 登录，直接看[评论前端的登录回调](frontend.md#接入登录)。

| 平台特征 | 接入位置 | 现有参考 |
| --- | --- | --- |
| 标准 OAuth 2.0 授权码流程，用户资料有稳定的顶层 ID | 增加一个 Spring 登录配置 | [GitHub](../../src/main/resources/application-github.yml)、[`DefaultOAuthProvider`](../../src/main/java/io/github/aaaasssddf/nightcord/security/DefaultOAuthProvider.java) |
| 平台支持 OIDC 发现和 ID Token | 先复用 `oidc` 配置，多个签发方并存时增加独立注册 | [通用 OIDC](../../src/main/resources/application-oidc.yml)、[Google](../../src/main/resources/application-google.yml) |
| Spring 已成功认证，身份要用多个字段组合 | 增加有优先级的 `OAuthProvider` 或 `OidcProvider` | [`AuthService.identifyExternal`](../../src/main/java/io/github/aaaasssddf/nightcord/service/AuthService.java) |
| 普通 OAuth 的令牌交换或用户资料请求有特殊要求 | 注册 `OAuthClientAdapter`，适配平台通信 | [`QqOAuthClient`](../../src/main/java/io/github/aaaasssddf/nightcord/security/QqOAuthClient.java) |
| 需要专属登录图标、认证标识或头像 | 注册 `LoginPlatformAdapter`，提供展示信息和头像规则 | [`GithubPlatformAdapter`](../../src/main/java/io/github/aaaasssddf/nightcord/adapter/GithubPlatformAdapter.java)、[`QqPlatformAdapter`](../../src/main/java/io/github/aaaasssddf/nightcord/adapter/QqPlatformAdapter.java) |

## 先看接口与调用顺序

[`AuthProvider<C, I extends AuthIdentity>`](../../src/main/java/io/github/aaaasssddf/nightcord/security/AuthProvider.java) 只定义 `authenticate(C)`。三类子接口各有自己的输入和输出。

| 子接口 | 输入 | 结果与选择方式 |
| --- | --- | --- |
| [`OAuthProvider`](../../src/main/java/io/github/aaaasssddf/nightcord/security/OAuthProvider.java) | `OAuth2AuthenticationToken`，主体为普通 OAuth 用户 | `AuthIdentity.External`，默认使用 `oauth2:<注册 ID>` 与 `principal.getName()` |
| [`OidcProvider`](../../src/main/java/io/github/aaaasssddf/nightcord/security/OidcProvider.java) | `OAuth2AuthenticationToken`，主体为 `OidcUser` | `AuthIdentity.External`，使用已验证 ID Token 的 `iss` 和 `sub` |
| [`GuestAccountProvider`](../../src/main/java/io/github/aaaasssddf/nightcord/security/GuestAccountProvider.java) | 本次评论的 `Profile` | `AuthIdentity.Guest`，由发布流程调用，不签发登录会话 |

1. 启动时，[`LoginProviders`](../../src/main/java/io/github/aaaasssddf/nightcord/security/LoginProviders.java) 遍历可迭代的 `ClientRegistrationRepository`，收集授权码注册。注册 ID 必须匹配 `[A-Za-z0-9_-][A-Za-z0-9._-]*`。含 `openid` scope 的渠道显示为 OIDC。`GET /api/auth/providers` 返回渠道信息。
2. 浏览器打开 `/oauth2/authorization/{id}?origin=…`。[`ExternalLoginFlow`](../../src/main/java/io/github/aaaasssddf/nightcord/filter/ExternalLoginFlow.java) 校验来源和频率，将来源及前端类型与本次授权请求绑定。Spring Security 处理授权、回调、令牌交换和用户资料读取。
3. 回调成功后，`ExternalLoginFlow` 检查渠道与实际协议。`AuthService` 按主体是否为 `OidcUser` 选择对应的策略列表，再按 Spring 排序调用首个 `supports` 为真的实现。该实现拒绝认证时流程中止。单独实现顶层 `AuthProvider` 不会进入这两组列表。
4. 服务用 [`AuthIdentity.External(issuer, subject)`](../../src/main/java/io/github/aaaasssddf/nightcord/entity/AuthIdentity.java) 查找或新建绑定，再通过 [`SessionService`](../../src/main/java/io/github/aaaasssddf/nightcord/service/SessionService.java) 签发本站会话。邮箱、昵称只用作资料，不能据此合并账号。登录弹窗只向已批准的来源发送本站会话。

## 第一步　配置标准 OAuth 平台

假设 Acme 支持授权码流程、PKCE 和标准用户资料接口，返回 `{"id":"42","name":"Reader"}`。新增 `src/main/resources/application-acme.yml`。示例使用保留域名，实际接入时按平台文档替换三个端点、权限范围和客户端认证方式。

```yaml
spring:
  security:
    oauth2:
      client:
        registration:
          acme:
            provider: acme
            client-name: Acme
            client-id: ${ACME_CLIENT_ID}
            client-secret: ${ACME_CLIENT_SECRET}
            client-authentication-method: client_secret_basic
            authorization-grant-type: authorization_code
            redirect-uri: "${NIGHTCORD_LOGIN_BASE:{baseUrl}}/login/oauth2/code/{registrationId}"
            scope: read_profile
        provider:
          acme:
            authorization-uri: https://id.example.org/oauth/authorize
            token-uri: https://id.example.org/oauth/token
            user-info-uri: https://id.example.org/api/me
            user-name-attribute: id
```

这里的 `acme` 同时用作配置文件名中的 profile、客户端注册 ID 和提供方配置名。Spring 用 `user-name-attribute` 指定的字段构造主体名称。按这个示例，用户对应 `("oauth2:acme", "42")`。上线后保持注册 ID 和标识规则稳定，变更前先规划已有绑定迁移。字段映射见 [Spring Security 客户端配置](https://docs.spring.io/spring-security/reference/6.5/servlet/oauth2/login/core.html)。

在平台登记后端回调地址 `http://127.0.0.1:8080/login/oauth2/code/acme`，并按平台要求改用公开 HTTPS 地址。在 PowerShell 7 中启用配置。

```powershell
$env:SPRING_PROFILES_ACTIVE = 'sqlite,acme'
$env:ACME_CLIENT_ID = Read-Host 'Acme Client ID'
$env:ACME_CLIENT_SECRET = Read-Host 'Acme Client Secret' -MaskInput
$env:NIGHTCORD_ALLOWED_ORIGINS = 'http://127.0.0.1:18089'
.\mvnw.cmd spring-boot:run
```

保留一个数据库 profile。`NIGHTCORD_ALLOWED_ORIGINS` 填博客来源，精确到协议、主机和端口。反向代理后用 `NIGHTCORD_LOGIN_BASE` 指定后端公开地址，末尾不加斜杠。使用 Compose 时在 `services.nightcord.environment` 添加 `ACME_CLIENT_ID:`、`ACME_CLIENT_SECRET:`，同步更新模板和[渠道列表](../accounts.md#启用外部登录)，真实密钥通过运行环境传入。

若平台支持 OIDC，先试 `SPRING_PROFILES_ACTIVE=sqlite,oidc`，配置 `OIDC_ISSUER_URI`、`OIDC_CLIENT_ID`、`OIDC_CLIENT_SECRET` 和可选的 `OIDC_CLIENT_NAME`。默认回调结尾为 `/oidc`。同一部署需要多个签发方时，按 [`application-oidc.yml`](../../src/main/resources/application-oidc.yml) 复制出独立的 registration 和 provider，使用不同的注册 ID 和凭证变量。保留 `openid` scope 及 [`DefaultOidcProvider`](../../src/main/java/io/github/aaaasssddf/nightcord/security/DefaultOidcProvider.java) 对过期时间、HTTPS 签发方和主体的检查。

## 第二步　仅在身份规则特殊时增加策略

如果 Acme 的 `id` 只在租户内唯一，且平台还返回不可变的 `tenant`，应在首次上线前选择组合标识。此例约定租户名不含冒号。将 `AcmeOAuthProvider.java` 放入 [`security`](../../src/main/java/io/github/aaaasssddf/nightcord/security)。平台缺少租户信息时应拒绝登录，避免意外使用仅含 `id` 的默认规则。

```java
package io.github.aaaasssddf.nightcord.security;

import io.github.aaaasssddf.nightcord.entity.AuthIdentity;
import org.springframework.core.annotation.Order;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.stereotype.Component;

@Component
@Order(0)
public class AcmeOAuthProvider implements OAuthProvider {
    @Override
    public boolean supports(OAuth2AuthenticationToken token) {
        return OAuthProvider.super.supports(token)
                && "acme".equals(token.getAuthorizedClientRegistrationId());
    }

    @Override
    public AuthIdentity.External authenticate(OAuth2AuthenticationToken token) {
        if (!supports(token) || !token.isAuthenticated()) throw AuthIdentity.invalidExternal();
        Object tenant = token.getPrincipal().getAttributes().get("tenant");
        String id = token.getPrincipal().getName();
        if (!(tenant instanceof String name) || !name.matches("[A-Za-z0-9_-]{1,64}")
                || id == null || id.isBlank()) {
            throw AuthIdentity.invalidExternal();
        }
        return new AuthIdentity.External("oauth2:acme", name + ":" + id);
    }
}
```

`supports` 只判断协议和注册 ID。字段合法性放在 `authenticate`，防止无效输入落到默认策略。`External` 限制 `issuer` 最长 1024 字符、`subject` 最长 255 字符。对 OIDC 的额外业务校验，应先复用默认实现取得已验证的 `iss` 和 `sub`，保留这对身份标识。

## 按需增加通信和展示适配器

两个适配器可以独立使用，都通过 Spring Bean 注册。启用渠道仍需第一步的客户端配置。平台通信成功后，本站身份认证仍由 `OAuthProvider` 或 `OidcProvider` 负责。

### 适配非标准 OAuth 接口

如果获取令牌或读取用户资料时已经失败，身份策略尚未执行。在 [`security`](../../src/main/java/io/github/aaaasssddf/nightcord/security) 包实现 [`OAuthClientAdapter`](../../src/main/java/io/github/aaaasssddf/nightcord/security/OAuthClientAdapter.java)，加上 `@Component`。[注册表 `OAuthClientAdapters`](../../src/main/java/io/github/aaaasssddf/nightcord/security/OAuthClientAdapters.java) 按注册 ID 自动选择适配器，无需在 [`SecurityConfig`](../../src/main/java/io/github/aaaasssddf/nightcord/config/SecurityConfig.java) 添加平台分支。

| 方法 | 实现约定 |
| --- | --- |
| `registrationId()` | 返回配置的注册 ID，例如 `acme`。即使渠道未启用，同类适配器也不能声明重复 ID |
| `validate(client)` | 可选。仅在匹配的普通 OAuth 授权码渠道已启用时检查凭证或其他配置 |
| `usePkce()` | 默认启用 PKCE。只有确认平台不支持时才为该平台覆盖，保留 Spring 的 state 校验 |
| `exchange(grant)` | 用授权码换取令牌，返回 `OAuth2AccessTokenResponse` |
| `loadUser(request)` | 读取并核实平台用户资料，返回 `OAuth2User`，确保主体名称能稳定标识账号 |

未匹配专用适配器时，注册表使用 Spring 的标准客户端。OIDC 即使注册 ID 与通信适配器相同，也沿用标准流程。QQ 示例在 `loadUser` 中核对应用 ID，把 `AppID:OpenID` 作为主体名称，后续复用 `DefaultOAuthProvider`。适配器失败时应终止本次登录，避免记录含凭证的完整 URL。

### 共用登录图标、认证标识和头像

[Artalk](../../src/main/java/io/github/aaaasssddf/nightcord/controller/ArtalkAuthController.java) 和 [Waline](../../src/main/java/io/github/aaaasssddf/nightcord/controller/WalineAuthController.java) 通过 [`LoginPlatforms`](../../src/main/java/io/github/aaaasssddf/nightcord/adapter/LoginPlatforms.java) 取得登录按钮。没有专属适配器时，使用配置的渠道名称和通用 OAuth 或 OIDC 图标。要展示 Acme 专属标识，在 [`adapter`](../../src/main/java/io/github/aaaasssddf/nightcord/adapter) 包新增 `AcmePlatformAdapter.java`，实现 [`LoginPlatformAdapter`](../../src/main/java/io/github/aaaasssddf/nightcord/adapter/LoginPlatformAdapter.java)。

下面假设 Acme 可选的 `avatar_url` 形如 `https://images.example.org/users/42.png`。如果只需要图标和名称，保留 `badge()` 即可。

```java
package io.github.aaaasssddf.nightcord.adapter;

import io.github.aaaasssddf.nightcord.entity.AuthBadge;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.List;

@Component
public final class AcmePlatformAdapter implements LoginPlatformAdapter {
    @Override
    public AuthBadge badge() {
        return new AuthBadge("acme", "Acme");
    }

    @Override
    public List<String> avatarFields() {
        return List.of("avatar_url");
    }

    @Override
    public URI trustedAvatar(URI candidate) {
        if (!"https".equalsIgnoreCase(candidate.getScheme())
                || !"images.example.org".equalsIgnoreCase(candidate.getHost())
                || !candidate.getRawPath().matches("/users/[0-9]+[.]png")) return null;
        return URI.create("https://images.example.org" + candidate.getRawPath());
    }
}
```

- **注册与历史数据**。默认 `registrationId()` 为标识代号 `acme`，`issuer()` 为 `oauth2:acme`。前者关联登录按钮，后者匹配数据库中已绑定的账号和历史评论。若两者与默认值不同，分别覆盖对应方法。OIDC 应按 [Google 示例](../../src/main/java/io/github/aaaasssddf/nightcord/adapter/GooglePlatformAdapter.java) 返回与 ID Token 中 `iss` 完全一致的地址。即使暂时停用渠道，也应保留展示适配器。
- **代号与图标**。[认证代号](../../src/main/java/io/github/aaaasssddf/nightcord/entity/AuthBadge.java) 须匹配 `[a-z][a-z0-9_-]{0,63}`，避开 `guest`、`unknown`、`oauth2` 和 `oidc`。注册 ID、签发方和代号各自必须唯一。将 `acme.svg` 放到 [`src/main/resources/static/artalk/icons/`](../../src/main/resources/static/artalk/icons)，供两个登录按钮和 Artalk 评论标识使用。可覆盖 `loginIcon()` 指定其他 SVG 或 PNG 文件名，评论标识仍使用 `acme.svg`。Artalk 的按钮文案可用 `actionLabel()` 单独设置。
- **头像来源**。注册表按 `avatarFields()` 的顺序读取资料，过滤无效地址和带用户信息、端口或片段的地址。由 `trustedAvatar` 校验具体主机和路径，无法确认时返回 `null`。仅接受最终的 HTTPS 地址，交给 [`AvatarService`](../../src/main/java/io/github/aaaasssddf/nightcord/service/AvatarService.java) 和[下载器](../../src/main/java/io/github/aaaasssddf/nightcord/service/HttpAvatarDownloader.java) 处理。没有可信头像时仍可登录。

## 回归验证

```powershell
.\mvnw.cmd "-Dtest=LoginProfilesTest,ExternalProviderTest,AuthProviderIntegrationTest,ExternalLoginFlowTest,QqLoginFlowTest,OAuthClientAdaptersTest,LoginPlatformsTest,AvatarServiceTest" test
```

- 仿照 [`LoginProfilesTest`](../../src/test/java/io/github/aaaasssddf/nightcord/security/LoginProfilesTest.java) 使用假凭证加载 `test,acme`，验证渠道列表、授权跳转的目标主机、回调地址、state、PKCE 和未授权来源被拒绝。渠道出现在列表只说明完成注册。
- 仿照 [`ExternalProviderTest`](../../src/test/java/io/github/aaaasssddf/nightcord/security/ExternalProviderTest.java) 和 [`AuthProviderIntegrationTest`](../../src/test/java/io/github/aaaasssddf/nightcord/service/AuthProviderIntegrationTest.java) 验证不同平台、租户的同名 ID 不会合并，缺失字段不能回退，重复登录命中原账号。
- 参考 [`OAuthClientAdaptersTest`](../../src/test/java/io/github/aaaasssddf/nightcord/security/OAuthClientAdaptersTest.java) 覆盖按 ID 分发、重复注册和 OIDC 隔离。仿照 [`QqLoginFlowTest`](../../src/test/java/io/github/aaaasssddf/nightcord/filter/QqLoginFlowTest.java) 用本地模拟服务验证令牌交换、用户信息读取和失败回调。
- 参考 [`LoginPlatformsTest`](../../src/test/java/io/github/aaaasssddf/nightcord/adapter/LoginPlatformsTest.java) 验证两个前端的按钮、历史评论标识、注册冲突和不可信头像地址。最后用目标平台的测试应用完成一次浏览器授权、发评和退出。
