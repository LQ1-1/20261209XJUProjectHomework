package com.examtracker.admin.dashboard;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import static com.examtracker.admin.dashboard.DashboardService.*;

@RestController
@RequestMapping("/api/v1/admin/dashboard")
@RequiredArgsConstructor
class DashboardController {
    private final DashboardService service;

    @GetMapping
    Summary summary() { return service.summary(); }

    @GetMapping("/{metric}")
    Page page(@PathVariable Metric metric, @RequestParam(required=false) PlanState state,
              @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return service.page(metric,state,page,size);
    }
}
