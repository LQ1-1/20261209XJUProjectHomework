package com.examtracker.datasource;

import com.examtracker.security.AdminPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

import static com.examtracker.datasource.SourceData.*;

@RestController
@RequestMapping("/api/v1/admin/sources")
@RequiredArgsConstructor
class SourceController {
    private final SourceService service;

    @GetMapping("/scopes")
    List<Scope> scopes() { return service.scopes(); }

    @PutMapping("/scopes")
    Scope scope(@Valid @RequestBody ScopeInput input, @AuthenticationPrincipal AdminPrincipal actor) {
        return service.saveScope(input, actor.id());
    }

    @GetMapping("/templates")
    List<Template> templates(@RequestParam long countryId, @RequestParam long typeId) {
        return service.available(countryId, typeId);
    }

    @GetMapping("/template-updates")
    List<TemplateUpdate> updates() { return service.updates(); }

    @GetMapping
    List<Detail> list(@RequestParam long scopeId) { return service.list(scopeId); }

    @GetMapping("/{id}")
    Detail get(@PathVariable long id) { return service.get(id); }

    @GetMapping("/{id}/evidence")
    Evidence evidence(@PathVariable long id, @RequestParam long version) {
        return service.evidence(id, version);
    }

    @PostMapping
    Detail create(@Valid @RequestBody Create input, @AuthenticationPrincipal AdminPrincipal actor) {
        return service.create(input, actor.id());
    }

    @PutMapping("/{id}/draft")
    Detail edit(@PathVariable long id, @Valid @RequestBody Edit input, @AuthenticationPrincipal AdminPrincipal actor) {
        return service.edit(id, input, actor.id());
    }

    @DeleteMapping("/{id}/draft")
    Detail discard(@PathVariable long id, @RequestParam long version, @AuthenticationPrincipal AdminPrincipal actor) {
        return service.discard(id, version, actor.id());
    }

    @PostMapping("/{id}/ignore")
    Detail ignore(@PathVariable long id, @Valid @RequestBody Ignore input, @AuthenticationPrincipal AdminPrincipal actor) {
        return service.ignore(id, input, actor.id());
    }

    @PostMapping("/{id}/review")
    Detail review(@PathVariable long id, @Valid @RequestBody Review input, @AuthenticationPrincipal AdminPrincipal actor) {
        return service.review(id, input, actor.id());
    }

    @PostMapping("/{id}/revoke")
    Detail revoke(@PathVariable long id, @Valid @RequestBody Revision input, @AuthenticationPrincipal AdminPrincipal actor) {
        return service.revoke(id, input.version(), actor.id());
    }

    @PostMapping("/{id}/publish")
    Detail publish(@PathVariable long id, @Valid @RequestBody Revision input, @AuthenticationPrincipal AdminPrincipal actor) {
        return service.publish(id, input.version(), actor.id());
    }

    @PatchMapping("/{id}")
    Detail enable(@PathVariable long id, @Valid @RequestBody Switch input, @AuthenticationPrincipal AdminPrincipal actor) {
        return service.enable(id, input, actor.id());
    }
}
