package io.github.aaaasssddf.nightcord.controller;

import io.github.aaaasssddf.nightcord.entity.Account;
import io.github.aaaasssddf.nightcord.security.LoginProviders;
import io.github.aaaasssddf.nightcord.service.AccountService;
import io.github.aaaasssddf.nightcord.service.SessionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final LoginProviders providers;
    private final SessionService sessions;
    private final AccountService accounts;

    AuthController(LoginProviders providers, SessionService sessions, AccountService accounts) {
        this.providers = providers;
        this.sessions = sessions;
        this.accounts = accounts;
    }

    public record Profile(@NotBlank @Size(max = 100) String nickname, @Size(max = 2048) String website) {}

    @GetMapping("/providers")
    public List<LoginProviders.Option> providers() {
        return providers.options();
    }

    @GetMapping("/me")
    public Account me(@AuthenticationPrincipal Account account) {
        return account;
    }

    @PutMapping("/me")
    public Account update(@AuthenticationPrincipal Account account, @Valid @RequestBody Profile body) {
        return accounts.updateProfile(account.id(), body.nickname(), body.website());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@RequestHeader(HttpHeaders.AUTHORIZATION) String authorization) {
        sessions.logout(authorization.substring("Bearer".length()).strip());
    }

    @PostMapping("/logout-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logoutAll(@AuthenticationPrincipal Account account) {
        sessions.revokeAll(account.id());
    }
}
