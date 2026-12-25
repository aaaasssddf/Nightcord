package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.entity.AuthIdentity;
import io.github.aaaasssddf.nightcord.repository.IdentityRepository;
import io.github.aaaasssddf.nightcord.security.OAuthProvider;
import io.github.aaaasssddf.nightcord.security.OidcProvider;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/** 仅信任 Spring Security 已验证的身份。按平台用户标识关联资料，不按邮箱匹配。 */
@Service
public class AuthService {
    private final List<OAuthProvider> oauth;
    private final List<OidcProvider> oidc;
    private final IdentityRepository profiles;
    private final SessionService sessions;
    private final ProfileAvatarUpdater avatars;
    private final TransactionTemplate transactions;
    private final Validator validator;

    AuthService(List<OAuthProvider> oauth, List<OidcProvider> oidc, IdentityRepository profiles,
                SessionService sessions, TransactionTemplate transactions, Validator validator,
                ProfileAvatarUpdater avatars) {
        this.oauth = oauth;
        this.oidc = oidc;
        this.profiles = profiles;
        this.sessions = sessions;
        this.avatars = avatars;
        this.transactions = transactions;
        this.validator = validator;
    }

    public AuthIdentity.External identifyExternal(OAuth2AuthenticationToken token) {
        if (token == null || !token.isAuthenticated()) throw AuthIdentity.invalidExternal();
        if (token.getPrincipal() instanceof OidcUser) {
            return oidc.stream().filter(p -> p.supports(token)).findFirst()
                    .orElseThrow(AuthIdentity::invalidExternal).authenticate(token);
        }
        return oauth.stream().filter(p -> p.supports(token)).findFirst()
                .orElseThrow(AuthIdentity::invalidExternal).authenticate(token);
    }

    public SessionService.Login login(OAuth2AuthenticationToken token) {
        var identity = identifyExternal(token);
        var attributes = token.getPrincipal().getAttributes();
        var login = signIn(identity, attributes);
        try {
            if (avatars.refresh(login.user(), attributes)) {
                return new SessionService.Login(login.token(), login.expiresAt(), profiles.get(login.user().id()));
            }
        } catch (DataAccessException unavailable) {
            // 头像是可选资料，缓存暂时无法更新时仍使用已签发的会话。
        }
        return login;
    }

    private SessionService.Login signIn(AuthIdentity.External identity, Map<String, Object> attributes) {
        var existing = profiles.findIdentity(identity);
        if (existing.isPresent()) return issue(existing.get());

        String name = displayName(attributes);
        String email = contact(attributes);
        try {
            // 绑定外部身份或签发首次会话失败时，一并回滚新建的用户资料。
            return transactions.execute(tx -> issue(profiles.createIdentity(identity, name, email, null)));
        } catch (DataAccessException conflict) {
            // 首次登录可能同时收到两次回调。只有外部身份完全一致时，才能复用先创建的用户资料。
            return issue(profiles.findIdentity(identity).orElseThrow(() -> conflict));
        }
    }

    private SessionService.Login issue(AuthIdentity.Member profile) {
        if (!profile.account().enabled()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Sign-in disabled");
        }
        return sessions.issue(profile);
    }

    private String displayName(Map<String, Object> attributes) {
        for (String field : List.of("nickname", "preferred_username", "login", "name")) {
            if (attributes.get(field) instanceof String value && !value.isBlank()) {
                String name = value.strip();
                if (name.length() <= 100 && name.chars().noneMatch(Character::isISOControl)) return name;
            }
        }
        return "Reader";
    }

    private record Contact(@Email @Size(max = 254) String email) {}

    private String contact(Map<String, Object> attributes) {
        if (attributes.get("email") instanceof String email && !email.isBlank()
                && validator.validate(new Contact(email.strip())).isEmpty()) return email.strip();
        return null;
    }
}
