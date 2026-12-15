package com.examtracker.review;

import com.examtracker.security.AdminPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.examtracker.review.ReviewData.*;

@RestController
@RequestMapping("/api/v1/admin/reviews")
@RequiredArgsConstructor
class ReviewController {
    private final ReviewService service;

    @GetMapping
    List<Task> list(@RequestParam(defaultValue="PENDING") State status, @RequestParam(required=false) Kind kind,
                    @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return service.list(status,kind,page,size);
    }

    @GetMapping("/{id}")
    Preview preview(@PathVariable long id) { return service.preview(id); }

    @PostMapping("/{id}/decision")
    Task decide(@PathVariable long id, @RequestBody @Valid Decision decision, @AuthenticationPrincipal AdminPrincipal actor) {
        return service.decide(id,decision,actor.id());
    }
}
