package com.examtracker.exam.session;

import com.examtracker.security.AdminPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

import static com.examtracker.exam.session.SessionData.*;

@RestController
@RequestMapping("/api/v1/admin/exams")
@RequiredArgsConstructor
class SessionController {
    private final SessionService service;

    @GetMapping("/{id}")
    Detail get(@PathVariable long id) {
        return service.get(id);
    }

    @GetMapping("/{id}/history")
    List<Revision> history(@PathVariable long id) {
        return service.history(id);
    }

    @PostMapping
    Detail create(@Valid @RequestBody Input data, @AuthenticationPrincipal AdminPrincipal actor) {
        return service.save(null, data, actor.id());
    }

    @PutMapping("/{id}")
    Detail replace(@PathVariable long id, @Valid @RequestBody Input data, @AuthenticationPrincipal AdminPrincipal actor) {
        return service.save(id, data, actor.id());
    }
}
