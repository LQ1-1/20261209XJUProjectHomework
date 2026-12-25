package com.examtracker.rezeption;

import com.examtracker.exam.catalog.CatalogService.*;
import com.examtracker.exam.session.Search;
import com.examtracker.geography.GeographyService.*;
import com.examtracker.common.directory.Names;
import java.time.LocalDate;
import java.util.*;
import static com.examtracker.rezeption.IntentModel.*;

// One short-lived instance per request. IDs are always resolved against the current public directory.
final class Conditions {
    enum Field { EXAM, TYPE, LEVEL, PLACE, CITY, CENTER, DATE }
    record Context(Search query, Action goal, Field pending, Dates unresolved, Field missingPlace) {}
    record Option(long id, String name) {}
    final Catalog catalog;
    final Filters geo;
    final Locale locale;
    Action goal = Action.EXAMS;
    Field pending;
    Dates unresolved;
    Dates examDates, registrationDates;
    Long brand;
    Type type;
    Label level;
    FilterCountry country;
    FilterCity city;
    FilterCenter center;
    List<Option> places = List.of();
    Field missingPlace;

    Conditions(Catalog catalog, Filters geo, Locale locale, Context context) {
        this.catalog = catalog;
        this.geo = geo;
        this.locale = locale;
        if (context == null) return;
        var q = context.query();
        if (q == null || q.languageIds() != null || q.statuses() != null || q.page() != 1 || q.size() != 10
                || q.scope() != Search.Scope.CURRENT || q.sort() != Search.Sort.EXAM_ASC
                || (context.goal() != Action.EXAMS && context.goal() != Action.CENTERS))
            throw new IllegalArgumentException();
        goal = context.goal();
        pending = context.pending();
        unresolved = context.unresolved();
        missingPlace = context.missingPlace();
        if (missingPlace != null && missingPlace != Field.PLACE && missingPlace != Field.CITY && missingPlace != Field.CENTER)
            throw new IllegalArgumentException();
        brand = one(q.brandIds());
        if (brand != null && catalog.brands().stream().noneMatch(b -> brand.equals(b.id()))) throw new IllegalArgumentException();
        if (q.typeIds() != null) type = catalog.types().stream().filter(t -> one(q.typeIds()).equals(t.id()))
                .findFirst().orElseThrow(IllegalArgumentException::new);
        if (type != null && brand != null) throw new IllegalArgumentException();
        if (q.levelIds() != null) level = levels().stream().filter(l -> one(q.levelIds()).equals(l.id()))
                .findFirst().orElseThrow(IllegalArgumentException::new);
        if (q.countryIds() != null) country = country(one(q.countryIds()));
        if (q.cityIds() != null) city = geo.cities().stream().filter(c -> one(q.cityIds()).equals(c.id())
                && country != null && c.countryId() == country.id()).findFirst().orElseThrow(IllegalArgumentException::new);
        if (q.centerIds() != null) center = geo.centers().stream().filter(c -> one(q.centerIds()).equals(c.id())
                && city != null && c.cityId() == city.id()).findFirst().orElseThrow(IllegalArgumentException::new);
        if (q.examFrom() != null || q.examTo() != null) examDates = new Dates(q.examFrom(),q.examTo());
        if (q.registrationFrom() != null || q.registrationTo() != null)
            registrationDates = new Dates(q.registrationFrom(),q.registrationTo());
    }

    private static Long one(List<Long> values) {
        if (values == null) return null;
        if (values.size() != 1 || values.getFirst() == null) throw new IllegalArgumentException();
        return values.getFirst();
    }

    private FilterCountry country(long id) {
        return geo.countries().stream().filter(c -> c.id() == id).findFirst().orElseThrow(IllegalArgumentException::new);
    }

    List<Type> types() {
        return catalog.types().stream().filter(t -> brand == null || brand == t.brandId()).toList();
    }

    List<Label> levels() {
        return catalog.levels().stream().filter(l -> type != null && type.levelIds().contains(l.id())).toList();
    }

    private static boolean matches(String input, Names names) {
        return input.equalsIgnoreCase(names.zh()) || input.equalsIgnoreCase(names.en())
                || input.equalsIgnoreCase(names.de()) || input.equalsIgnoreCase(names.local());
    }

    void merge(Intent i, String message, LocalDate today) {
        if (i.action() != Action.FOLLOW) goal = i.action();
        String exam = i.exam().strip();
        if (pending == Field.EXAM || pending == Field.TYPE) {
            for (var candidate : types()) {
                if (candidate.name().equalsIgnoreCase(message)) exam = candidate.name();
            }
        }
        chooseType(exam);
        String selectedLevel = pending == Field.LEVEL && levels().stream().anyMatch(l -> message.equalsIgnoreCase(l.name()))
                ? message : i.level().strip();
        if (!selectedLevel.isEmpty()) {
            level = levels().stream().filter(l -> selectedLevel.equalsIgnoreCase(l.name())).findFirst().orElse(null);
            if (type != null && type.levelIds().isEmpty()) throw new IllegalArgumentException();
        }
        location(i,message);
        dates(i,today);
        pending = null;
    }

    private void chooseType(String exam) {
        if (!exam.isEmpty()) {
            var previous = type;
            type = catalog.types().stream().filter(t -> exam.equalsIgnoreCase(t.name())).findFirst().orElse(null);
            brand = type == null ? catalog.brands().stream().filter(b -> exam.equalsIgnoreCase(b.name()))
                    .map(Label::id).findFirst().orElse(null) : null;
            if (brand != null && types().size() == 1) {
                type = types().getFirst();
                brand = null;
            }
            if (!Objects.equals(previous,type)) level = null;
        }
    }

    private static boolean matchesCity(String input, FilterCity city) {
        return matches(input,city.names()) || city.aliases().stream().anyMatch(input::equalsIgnoreCase);
    }

    private String cityLabel(FilterCity c) {
        return c.names().display(locale) + " · " + country(c.countryId()).names().display(locale) + " #" + c.id();
    }

    private void location(Intent i, String message) {
        String region = i.country().strip(), town = i.city().strip(), site = i.center().strip();
        boolean selected = pending == Field.CITY || pending == Field.CENTER;
        if (selected) {
            var selectedCities = geo.cities().stream().filter(c -> message.equals(cityLabel(c))).toList();
            if (pending == Field.CITY && selectedCities.size() == 1) {
                city = selectedCities.getFirst();
                country = country(city.countryId());
                center = null;
                missingPlace = null;
                return;
            }
            if (pending == Field.CENTER) {
                var selectedSites = geo.centers().stream().filter(c -> message.equals(siteLabel(c))).toList();
                if (selectedSites.size() == 1) {
                    center = selectedSites.getFirst();
                    city = parent(center);
                    country = country(city.countryId());
                    missingPlace = null;
                    return;
                }
            }
        }
        if (region.isEmpty() && town.isEmpty() && site.isEmpty() && !selected) return;
        missingPlace = null;
        var oldCountry = country;
        var oldCity = city;
        country = null;
        city = null;
        center = null;
        if (!region.isEmpty()) {
            country = geo.countries().stream().filter(c -> region.equalsIgnoreCase(c.code()) || matches(region,c.names()))
                    .findFirst().orElse(null);
            if (country == null) {
                // A city can land in the model's country slot. Keep normal ambiguity checks below.
                if (!town.isEmpty() || !site.isEmpty() || geo.cities().stream().noneMatch(c -> matchesCity(region,c))) {
                    missingPlace = Field.PLACE;
                    return;
                }
            }
        }
        String cityName = country == null && !region.isEmpty() ? region : town;
        if (!cityName.isEmpty() || pending == Field.CITY && region.isEmpty() && site.isEmpty()) {
            var cities = geo.cities().stream().filter(c -> country == null || country.id() == c.countryId())
                    .filter(c -> matchesCity(cityName,c)
                            || message.equals(cityLabel(c))).toList();
            if (cities.size() > 1 && country == null && oldCountry != null) {
                var local = cities.stream().filter(c -> c.countryId() == oldCountry.id()).toList();
                if (!local.isEmpty()) cities = local;
            }
            if (cities.size() != 1) {
                missingPlace = Field.CITY;
                places = cities.stream().map(c -> new Option(c.id(),cityLabel(c))).toList();
                return;
            }
            city = cities.getFirst();
            country = country(city.countryId());
        }
        if (!site.isEmpty() || pending == Field.CENTER && region.isEmpty() && town.isEmpty()) {
            var sites = geo.centers().stream().filter(c -> site.equalsIgnoreCase(c.name()) || message.equals(siteLabel(c)))
                    .filter(c -> city == null || c.cityId() == city.id())
                    .filter(c -> country == null || parent(c).countryId() == country.id()).toList();
            if (sites.size() > 1 && oldCity != null && city == null && country == null)
                sites = sites.stream().filter(c -> c.cityId() == oldCity.id()).toList();
            if (sites.size() != 1) {
                missingPlace = Field.CENTER;
                places = sites.stream().map(c -> new Option(c.id(),siteLabel(c))).toList();
                return;
            }
            center = sites.getFirst();
            city = parent(center);
            country = country(city.countryId());
        }
    }

    private FilterCity parent(FilterCenter c) {
        return geo.cities().stream().filter(x -> x.id() == c.cityId()).findFirst().orElseThrow();
    }

    private String siteLabel(FilterCenter c) { return c.name() + " · " + cityLabel(parent(c)); }

    private void dates(Intent i, LocalDate today) {
        DateKind kind = i.dateKind();
        if (kind == DateKind.CLEAR) {
            examDates = registrationDates = unresolved = null;
            return;
        }
        var range = i.period().isBlank() ? unresolved : Dates.parse(i.period(),today);
        if (range == null) return;
        switch (kind) {
            case EXAM -> examDates = range;
            case REGISTRATION -> registrationDates = range;
            default -> { unresolved = range; return; }
        }
        unresolved = null;
    }

    Search query() {
        return new Search(null, brand == null ? null : List.of(brand), type == null ? null : List.of(type.id()),
                level == null ? null : List.of(level.id()), country == null ? null : List.of(country.id()),
                city == null ? null : List.of(city.id()), center == null ? null : List.of(center.id()), null,
                examDates == null ? null : examDates.from(), examDates == null ? null : examDates.to(),
                registrationDates == null ? null : registrationDates.from(),
                registrationDates == null ? null : registrationDates.to(), null,null,1,10);
    }
}
