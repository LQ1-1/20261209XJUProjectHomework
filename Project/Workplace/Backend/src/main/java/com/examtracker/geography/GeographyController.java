package com.examtracker.geography;

import com.examtracker.geography.GeographyService.*;
import com.examtracker.security.AdminPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/geography")
@RequiredArgsConstructor
class GeographyController {
    private final GeographyService geography;

    @GetMapping("/countries")
    List<Place> countries() {
        return geography.countries(false);
    }

    @PutMapping("/countries/{id}")
    Place country(@PathVariable long id, @Valid @RequestBody CountryInput data,
                  @AuthenticationPrincipal AdminPrincipal actor) {
        return geography.updateCountry(id, data, actor.id());
    }

    @GetMapping("/cities")
    List<Place> cities(@RequestParam long countryId, @RequestParam(required = false) String name) {
        return geography.cities(countryId, name, false);
    }

    @PostMapping("/cities")
    @ResponseStatus(HttpStatus.CREATED)
    Place createCity(@Valid @RequestBody CityInput data, @AuthenticationPrincipal AdminPrincipal actor) {
        return geography.saveCity(null, data, actor.id());
    }

    @PutMapping("/cities/{id}")
    Place updateCity(@PathVariable long id, @Valid @RequestBody CityInput data,
                     @AuthenticationPrincipal AdminPrincipal actor) {
        return geography.saveCity(id, data, actor.id());
    }

    @GetMapping("/cities/{cityId}/aliases")
    List<Alias> aliases(@PathVariable long cityId) {
        return geography.aliases(cityId);
    }

    @PostMapping("/cities/{cityId}/aliases")
    @ResponseStatus(HttpStatus.CREATED)
    Alias addAlias(@PathVariable long cityId, @Valid @RequestBody AliasInput data,
                   @AuthenticationPrincipal AdminPrincipal actor) {
        return geography.addAlias(cityId, data.name(), actor.id());
    }

    @DeleteMapping("/cities/{cityId}/aliases/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeAlias(@PathVariable long cityId, @PathVariable long id, @AuthenticationPrincipal AdminPrincipal actor) {
        geography.removeAlias(cityId, id, actor.id());
    }

    @GetMapping("/centers")
    List<Center> centers(@RequestParam long cityId) {
        return geography.centers(cityId, false);
    }

    @PostMapping("/centers")
    @ResponseStatus(HttpStatus.CREATED)
    Center createCenter(@Valid @RequestBody CenterInput data, @AuthenticationPrincipal AdminPrincipal actor) {
        return geography.saveCenter(null, data, actor.id());
    }

    @PutMapping("/centers/{id}")
    Center updateCenter(@PathVariable long id, @Valid @RequestBody CenterInput data,
                        @AuthenticationPrincipal AdminPrincipal actor) {
        return geography.saveCenter(id, data, actor.id());
    }
}
