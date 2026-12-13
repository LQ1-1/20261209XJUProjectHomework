package com.examtracker.admin;

import com.examtracker.security.AdminPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
class AdminController {
    private final AdminService service;
    private final AdminMapper mapper;

    record Create(String username, String password) {}
    record Toggle(@NotNull Long version, @NotNull Boolean enabled) {}
    record Reset(@NotNull Long version, String temporaryPassword) {}
    record Change(String currentPassword, String newPassword) {}
    record Token(String headerName, String token) {}

    @GetMapping("/auth/csrf")
    Token csrf(CsrfToken token) {
        return new Token(token.getHeaderName(), token.getToken());
    }

    @GetMapping("/auth/me")
    AdminService.View me(@AuthenticationPrincipal AdminPrincipal actor) {
        return AdminService.View.from(mapper.selectById(actor.id()));
    }

    @PostMapping("/auth/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void change(@AuthenticationPrincipal AdminPrincipal actor, @RequestBody Change data) {
        service.change(actor.id(), actor.version(), data.currentPassword(), data.newPassword());
    }

    @GetMapping("/admin/accounts")
    List<AdminService.View> accounts() {
        return service.list();
    }

    @PostMapping("/admin/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    AdminService.View create(@AuthenticationPrincipal AdminPrincipal actor, @RequestBody Create data) {
        return service.create(actor.id(), data.username(), data.password());
    }

    @PatchMapping("/admin/accounts/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void toggle(@AuthenticationPrincipal AdminPrincipal actor, @PathVariable long id, @Valid @RequestBody Toggle data) {
        service.setEnabled(actor.id(), id, data.version(), data.enabled());
    }

    @PostMapping("/admin/accounts/{id}/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reset(@AuthenticationPrincipal AdminPrincipal actor, @PathVariable long id, @Valid @RequestBody Reset data) {
        service.reset(actor.id(), id, data.version(), data.temporaryPassword());
    }
}
