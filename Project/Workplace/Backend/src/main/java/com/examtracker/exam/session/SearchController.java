package com.examtracker.exam.session;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
class SearchController {
    private final SearchService service;

    @GetMapping("/api/v1/public/exams")
    SearchService.Page publicList(@ModelAttribute Search query) {
        return service.search(query, false);
    }

    @GetMapping("/api/v1/admin/exams")
    SearchService.Page adminList(@ModelAttribute Search query) {
        return service.search(query, true);
    }
}
