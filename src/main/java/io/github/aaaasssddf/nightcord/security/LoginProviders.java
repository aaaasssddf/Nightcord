package io.github.aaaasssddf.nightcord.security;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** 只公开已配置登录渠道的必要信息，禁止直接序列化 ClientRegistration。 */
@Component
public class LoginProviders {
    public static final String START = "/oauth2/authorization";
    public record Option(String id, String name, String protocol, String loginUrl) {}

    private final ClientRegistrationRepository clients;
    private final List<Option> options;
    private final List<String> origins;

    LoginProviders(ObjectProvider<ClientRegistrationRepository> registrations,
                   @Value("${nightcord.allowed-origins}") List<String> origins) {
        this.origins = origins;
        clients = registrations.getIfAvailable();
        var available = new ArrayList<Option>();
        if (clients instanceof Iterable<?> items) {
            for (var item : items) {
                if (!(item instanceof ClientRegistration client)
                        || !AuthorizationGrantType.AUTHORIZATION_CODE.equals(client.getAuthorizationGrantType())) continue;
                String id = client.getRegistrationId();
                if (!id.matches("[A-Za-z0-9_-][A-Za-z0-9._-]*")) {
                    throw new IllegalArgumentException("Invalid external login registration ID");
                }
                if (QqOAuthClient.REGISTRATION_ID.equals(id) && (missing(client.getClientId()) || missing(client.getClientSecret()))) {
                    throw new IllegalArgumentException("启用 qq 配置前请设置 QQ_APP_ID 和 QQ_APP_KEY");
                }
                String protocol = client.getScopes().contains(OidcScopes.OPENID) ? "OIDC" : "OAuth2";
                available.add(new Option(id, client.getClientName(), protocol, START + "/" + id));
            }
        }
        options = available.stream().sorted(Comparator.comparing(Option::id)).toList();
    }

    public List<Option> options() {
        return options;
    }

    private static boolean missing(String value) {
        return value == null || value.isBlank() || value.startsWith("${");
    }

    // 渠道发现、授权发起和弹窗回调必须使用同一份来源白名单。
    public boolean allowsOrigin(String origin) {
        if (origin == null || !origins.contains(origin)) return false;
        try {
            URI uri = URI.create(origin);
            return ("https".equals(uri.getScheme()) || "http".equals(uri.getScheme())) && uri.getHost() != null
                    && uri.getRawUserInfo() == null && uri.getRawPath().isEmpty()
                    && uri.getRawQuery() == null && uri.getRawFragment() == null;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    public ClientRegistrationRepository clients() {
        return clients;
    }
}
