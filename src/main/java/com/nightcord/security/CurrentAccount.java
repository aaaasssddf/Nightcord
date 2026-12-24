package com.nightcord.security;

import com.nightcord.entity.Account;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class CurrentAccount {
    public Optional<Account> current() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof Account account
                ? Optional.of(account) : Optional.empty();
    }
}
