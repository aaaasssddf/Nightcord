package io.github.aaaasssddf.nightcord.controller;

import io.github.aaaasssddf.nightcord.entity.Account;
import io.github.aaaasssddf.nightcord.service.AccountService;
import io.github.aaaasssddf.nightcord.service.SessionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/admin/users")
public class AdminUserController {
    private final AccountService accounts;
    private final SessionService sessions;

    AdminUserController(AccountService accounts, SessionService sessions) {
        this.accounts = accounts;
        this.sessions = sessions;
    }

    public record Access(@Pattern(regexp = "USER|ADMIN") String role, Boolean enabled) {}

    @GetMapping
    public List<Account> list(@RequestParam(defaultValue = "1") int page,
                              @RequestParam(defaultValue = "20") int limit) {
        return accounts.list(page, limit);
    }

    @PatchMapping("/{id}")
    public Account access(@AuthenticationPrincipal Account actor, @PathVariable long id,
                          @Valid @RequestBody Access body) {
        return accounts.changeAccess(actor, id, body.role(), body.enabled());
    }

    @DeleteMapping("/{id}/sessions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeAll(@PathVariable long id) {
        sessions.revokeAll(id);
    }
}
