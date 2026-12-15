package com.examtracker.audit;

import com.examtracker.security.AdminPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/settings/retention")
@RequiredArgsConstructor
class RetentionController {
    private final RetentionService settings;
    private final CleanupService cleanup;

    @GetMapping
    RetentionPolicy policy() { return settings.policy(); }

    @PutMapping
    RetentionPolicy update(@RequestBody @Valid RetentionPolicy p, @AuthenticationPrincipal AdminPrincipal actor) {
        return settings.configure(p, actor.id());
    }

    @GetMapping("/sources/{id}")
    RetentionService.SourceLimit source(@PathVariable long id) { return settings.source(id); }

    @PutMapping("/sources/{id}")
    RetentionService.SourceLimit limit(@PathVariable long id, @RequestBody @Valid RetentionService.Change input,
                                       @AuthenticationPrincipal AdminPrincipal actor) {
        return settings.change(id, input, actor.id());
    }

    @PostMapping("/cleanup")
    Map<String,Long> run(@AuthenticationPrincipal AdminPrincipal actor) {
        return cleanup.run(actor.id());
    }
}
