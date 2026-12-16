package com.examtracker.review;

import com.examtracker.security.AdminPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/settings/missing")
@RequiredArgsConstructor
class MissingPolicyController {
    private final MissingPolicy policies;

    @GetMapping({"", "/sources/{id}"})
    MissingPolicy.Policy get(@PathVariable(required=false) Long id) {
        return policies.get(id);
    }

    @PutMapping({"", "/sources/{id}"})
    MissingPolicy.Policy save(@PathVariable(required=false) Long id, @RequestBody @Valid MissingPolicy.Change input,
                              @AuthenticationPrincipal AdminPrincipal actor) {
        return policies.save(id,input,actor.id());
    }
}
