package com.examtracker.collector;

import com.examtracker.datasource.SourceData.Purpose;
import com.examtracker.datasource.SourceData.Revision;
import com.examtracker.security.AdminPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@ConditionalOnWebApplication
@RequestMapping("/api/v1/admin/sources/{id}/dispatch")
@RequiredArgsConstructor
class CollectionController {
    private final DispatchService service;
    private final CollectionScheduler scheduler;

    record Status(boolean processorReady, DispatchService.State state) {}

    @GetMapping
    Status get(@PathVariable long id) {
        return new Status(scheduler.ready(), service.state(id));
    }

    @PostMapping("/{purpose}")
    @ResponseStatus(HttpStatus.ACCEPTED)
    DispatchMapper.Task request(@PathVariable long id, @PathVariable Purpose purpose,
                                @RequestBody @Valid Revision revision, @AuthenticationPrincipal AdminPrincipal actor) {
        if (!scheduler.ready()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        return service.request(id, revision.version(), purpose, actor.id());
    }
}
