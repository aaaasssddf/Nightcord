package com.nightcord.security;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.stereotype.Component;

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

    LoginProviders(ObjectProvider<ClientRegistrationRepository> registrations) {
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
                String protocol = client.getScopes().contains(OidcScopes.OPENID) ? "OIDC" : "OAuth2";
                available.add(new Option(id, client.getClientName(), protocol, START + "/" + id));
            }
        }
        options = available.stream().sorted(Comparator.comparing(Option::id)).toList();
    }

    public List<Option> options() {
        return options;
    }

    public ClientRegistrationRepository clients() {
        return clients;
    }
}
