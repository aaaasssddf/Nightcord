package io.github.aaaasssddf.nightcord.service;

import io.github.aaaasssddf.nightcord.entity.Account;
import io.github.aaaasssddf.nightcord.repository.AccountProfileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.List;

import static org.springframework.http.HttpStatus.FORBIDDEN;

@Service
public class AccountService {
    private final AccountProfileRepository accounts;

    AccountService(AccountProfileRepository accounts) {
        this.accounts = accounts;
    }

    @Transactional
    public Account updateProfile(long id, String nickname, String website) {
        return accounts.updateProfile(id, nickname.strip(), normalizeWebsite(website));
    }

    public List<Account> list(int page, int limit) {
        return accounts.list(page, limit);
    }

    @Transactional
    public Account changeAccess(Account actor, long id, String role, Boolean enabled) {
        if (actor != null && actor.id() == id) {
            throw new ResponseStatusException(FORBIDDEN, "Cannot change your own access");
        }
        if (role == null && enabled == null) throw new IllegalArgumentException("Provide role or enabled");
        accounts.changeAccess(id, role, enabled);
        return accounts.get(id);
    }

    static String normalizeWebsite(String website) {
        if (website == null || website.isBlank()) return null;
        String link = website.strip();
        try {
            URI uri = URI.create(link);
            if (uri.getHost() != null && uri.getUserInfo() == null
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))) {
                return link;
            }
        } catch (IllegalArgumentException ignored) {
            // 校验失败时，错误消息中不回显格式有误的网址。
        }
        throw new IllegalArgumentException("website is invalid");
    }
}
