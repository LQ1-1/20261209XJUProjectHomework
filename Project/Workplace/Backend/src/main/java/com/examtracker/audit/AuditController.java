package com.examtracker.audit;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
class AuditController {
    private final AuditService audit;

    @GetMapping("/api/v1/admin/logs")
    AuditService.Page logs(@ModelAttribute AuditService.Query query) {
        return audit.search(query);
    }
}
