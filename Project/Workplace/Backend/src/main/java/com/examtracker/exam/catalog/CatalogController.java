package com.examtracker.exam.catalog;

import com.examtracker.exam.catalog.CatalogService.*;
import com.examtracker.security.AdminPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
class CatalogController {
    private final CatalogService service;

    @GetMapping({"/public/catalog", "/admin/catalog/supported"})
    Catalog active() {
        return service.active();
    }

    @GetMapping("/admin/catalog")
    Catalog all() {
        return service.list(false);
    }

    @PutMapping("/admin/catalog/languages/{id}")
    Language language(@PathVariable long id, @Valid @RequestBody LanguageInput input,
                      @AuthenticationPrincipal AdminPrincipal actor) {
        return service.updateLanguage(id, input, actor.id());
    }

    @PostMapping("/admin/catalog/brands")
    @ResponseStatus(HttpStatus.CREATED)
    Label createBrand(@Valid @RequestBody LabelInput input, @AuthenticationPrincipal AdminPrincipal actor) {
        return service.saveBrand(null, input, actor.id());
    }

    @PutMapping("/admin/catalog/brands/{id}")
    Label updateBrand(@PathVariable long id, @Valid @RequestBody LabelInput input,
                     @AuthenticationPrincipal AdminPrincipal actor) {
        return service.saveBrand(id, input, actor.id());
    }

    @PostMapping("/admin/catalog/levels")
    @ResponseStatus(HttpStatus.CREATED)
    Label createLevel(@Valid @RequestBody LabelInput input, @AuthenticationPrincipal AdminPrincipal actor) {
        return service.saveLevel(null, input, actor.id());
    }

    @PutMapping("/admin/catalog/levels/{id}")
    Label updateLevel(@PathVariable long id, @Valid @RequestBody LabelInput input,
                     @AuthenticationPrincipal AdminPrincipal actor) {
        return service.saveLevel(id, input, actor.id());
    }

    @PostMapping("/admin/catalog/types")
    @ResponseStatus(HttpStatus.CREATED)
    Type createType(@Valid @RequestBody TypeInput input, @AuthenticationPrincipal AdminPrincipal actor) {
        return service.saveType(null, input, actor.id());
    }

    @PutMapping("/admin/catalog/types/{id}")
    Type updateType(@PathVariable long id, @Valid @RequestBody TypeInput input,
                     @AuthenticationPrincipal AdminPrincipal actor) {
        return service.saveType(id, input, actor.id());
    }
}
