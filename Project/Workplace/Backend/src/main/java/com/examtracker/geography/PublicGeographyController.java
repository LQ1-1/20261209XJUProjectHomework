package com.examtracker.geography;

import com.examtracker.geography.GeographyService.Place;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Locale;

@RestController
@RequestMapping("/api/v1/public/geography")
@RequiredArgsConstructor
class PublicGeographyController {
    private final GeographyService geography;

    record Location(long id, String code, String name, String localName, String timezone) {
        static Location from(Place place, Locale locale) {
            String name = place.names().display(locale);
            String local = place.names().local();
            return new Location(place.id(), place.code(), name, name.equals(local) ? null : local, place.timezone());
        }
    }

    record Center(long id, String name, String timezone) {}

    @GetMapping("/filters")
    GeographyService.Filters filters() {
        return geography.publicFilters();
    }

    @GetMapping("/countries")
    List<Location> countries(Locale locale) {
        return geography.countries(true).stream().filter(c -> !"CN".equals(c.code())).map(place -> Location.from(place, locale)).toList();
    }

    @GetMapping("/cities")
    List<Location> cities(@RequestParam long countryId, @RequestParam(required = false) String name, Locale locale) {
        return geography.cities(countryId, name, true).stream().map(place -> Location.from(place, locale)).toList();
    }

    @GetMapping("/centers")
    List<Center> centers(@RequestParam long cityId) {
        return geography.centers(cityId, true).stream()
                .map(c -> new Center(c.id(), c.name(), c.timezone())).toList();
    }
}
