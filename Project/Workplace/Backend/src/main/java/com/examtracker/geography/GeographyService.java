package com.examtracker.geography;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.examtracker.common.directory.DirectoryWriter;
import com.examtracker.common.directory.Names;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import static com.examtracker.common.directory.DirectoryWriter.required;
import static com.examtracker.common.directory.Names.clean;
import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class GeographyService {
    private final CountryMapper countries;
    private final CityMapper cities;
    private final CityAliasMapper aliases;
    private final ExamCenterMapper centers;
    private final DirectoryWriter writer;
    private static final Set<String> ZONES = ZoneId.getAvailableZoneIds();

    public record CountryInput(@Valid @NotNull Names names, @NotNull Boolean enabled, @NotNull Long version) {}
    public record CityInput(@Positive long countryId, @Valid @NotNull Names names, @NotBlank String timezone,
                            @NotNull Boolean enabled, Long version) {}
    public record CenterInput(@Positive long cityId, @NotBlank @Size(max = 200) String name,
                              @Size(max = 1024) String officialUrl, @NotBlank String timezone,
                              @NotNull Boolean enabled, Long version) {}
    public record AliasInput(@NotBlank @Size(max = 128) String name) {}
    public record Place(long id, String code, Long countryId, Names names, String timezone, boolean enabled, long version) {}
    public record Center(long id, long cityId, String name, String officialUrl, String timezone, boolean enabled, long version) {}
    public record Alias(long id, long cityId, String name) {}
    public enum MatchStatus { MATCHED, NOT_ANNOUNCED, REVIEW_REQUIRED, DISABLED }
    public record Resolution(MatchStatus status, Long cityId) {}

    public List<Place> countries(boolean activeOnly) {
        return countries.selectList(Wrappers.<Country>lambdaQuery()
                .eq(activeOnly, Country::isEnabled, true).orderByAsc(Country::getCode))
                .stream().map(this::place).toList();
    }

    public record FilterCountry(long id, String code, Names names) {}
    public record FilterCity(long id, long countryId, Names names, List<String> aliases) {}
    public record FilterCenter(long id, long cityId, String name) {}
    public record Filters(List<FilterCountry> countries, List<FilterCity> cities, List<FilterCenter> centers) {}

    // Resolve all selectable labels in one read transaction, including deep links without a parent filter.
    public Filters publicFilters() {
        var regions = countries(true).stream().filter(c -> !"CN".equals(c.code()))
                .map(c -> new FilterCountry(c.id(), c.code(), c.names())).toList();
        if (regions.isEmpty()) return new Filters(regions, List.of(), List.of());
        var places = cities.selectList(Wrappers.<City>lambdaQuery().eq(City::isEnabled, true)
                .in(City::getCountryId, regions.stream().map(FilterCountry::id).toList())
                .orderByAsc(City::getId));
        if (places.isEmpty()) return new Filters(regions, List.of(), List.of());
        var ids = places.stream().map(City::getId).toList();
        var byCity = aliases.selectList(Wrappers.<CityAlias>lambdaQuery()
                .in(CityAlias::getCityId, ids).orderByAsc(CityAlias::getId)).stream()
                .collect(Collectors.groupingBy(CityAlias::getCityId,
                        Collectors.mapping(CityAlias::getAliasName, Collectors.toList())));
        var cityOptions = places.stream().map(c -> new FilterCity(c.getId(), c.getCountryId(),
                c.names(), byCity.getOrDefault(c.getId(), List.of()))).toList();
        var centerOptions = centers.selectList(Wrappers.<ExamCenter>lambdaQuery()
                .eq(ExamCenter::isEnabled, true).in(ExamCenter::getCityId, ids)
                .orderByAsc(ExamCenter::getId)).stream()
                .map(c -> new FilterCenter(c.getId(), c.getCityId(), c.getCenterName())).toList();
        return new Filters(regions, cityOptions, centerOptions);
    }

    public List<Place> cities(long countryId, String name, boolean activeOnly) {
        var country = required(countries, countryId);
        if (activeOnly && (!country.isEnabled() || "CN".equals(country.getCode()))) return List.of();
        String key = clean(name);
        var rows = key == null ? cities.selectList(Wrappers.<City>lambdaQuery()
                .eq(City::getCountryId, countryId).orderByAsc(City::getNameEn)) : cities.match(countryId, key);
        return rows.stream().filter(c -> !activeOnly || c.isEnabled()).map(this::place).toList();
    }

    // The caller must distinguish official omissions from parser failures.
    public Resolution resolve(long countryId, String raw, boolean officiallyOmitted) {
        if (!required(countries, countryId).isEnabled()) return new Resolution(MatchStatus.DISABLED, null);
        String name = clean(raw);
        if (name == null) return new Resolution(officiallyOmitted
                ? MatchStatus.NOT_ANNOUNCED : MatchStatus.REVIEW_REQUIRED, null);
        var matches = cities.match(countryId, name);
        if (matches.size() != 1) return new Resolution(MatchStatus.REVIEW_REQUIRED, null);
        City city = matches.getFirst();
        return city.isEnabled() ? new Resolution(MatchStatus.MATCHED, city.getId())
                : new Resolution(MatchStatus.DISABLED, null);
    }

    public List<Center> centers(long cityId, boolean activeOnly) {
        var city = required(cities, cityId);
        if (activeOnly) {
            var country = required(countries, city.getCountryId());
            if (!city.isEnabled() || !country.isEnabled() || "CN".equals(country.getCode())) return List.of();
        }
        return centers.selectList(Wrappers.<ExamCenter>lambdaQuery().eq(ExamCenter::getCityId, cityId)
                .eq(activeOnly, ExamCenter::isEnabled, true).orderByAsc(ExamCenter::getCenterName))
                .stream().map(this::view).toList();
    }

    public List<Alias> aliases(long cityId) {
        required(cities, cityId);
        return aliases.selectList(Wrappers.<CityAlias>lambdaQuery().eq(CityAlias::getCityId, cityId)
                .orderByAsc(CityAlias::getId)).stream()
                .map(a -> new Alias(a.getId(), a.getCityId(), a.getAliasName())).toList();
    }

    @Transactional
    public Place updateCountry(long id, CountryInput input, long actor) {
        Country row = required(countries, id);
        row.rename(input.names());
        row.setEnabled(input.enabled());
        return place(writer.save(countries, row, input.version(), actor, "COUNTRY"));
    }

    @Transactional
    public Place saveCity(Long id, CityInput input, long actor) {
        required(countries, input.countryId());
        City row = id == null ? new City() : required(cities, id);
        if (id != null && row.getCountryId() != input.countryId()) throw new ResponseStatusException(CONFLICT);
        row.setCountryId(input.countryId());
        row.rename(input.names());
        row.setTimezone(zone(input.timezone()));
        row.setEnabled(input.enabled());
        return place(writer.save(cities, row, input.version(), actor, "CITY"));
    }

    @Transactional
    public Alias addAlias(long cityId, String name, long actor) {
        required(cities, cityId);
        var alias = new CityAlias();
        alias.setCityId(cityId);
        alias.setAliasName(clean(name));
        writer.save(aliases, alias, null, actor, "CITY_ALIAS");
        return new Alias(alias.getId(), cityId, alias.getAliasName());
    }

    @Transactional
    public void removeAlias(long cityId, long aliasId, long actor) {
        int count = aliases.delete(Wrappers.<CityAlias>lambdaQuery().eq(CityAlias::getCityId, cityId)
                .eq(CityAlias::getId, aliasId));
        if (count != 1) throw new ResponseStatusException(NOT_FOUND);
        writer.logDelete(actor, "CITY_ALIAS", aliasId);
    }

    @Transactional
    public Center saveCenter(Long id, CenterInput input, long actor) {
        required(cities, input.cityId());
        var row = id == null ? new ExamCenter() : required(centers, id);
        if (id != null && row.getCityId() != input.cityId()) throw new ResponseStatusException(CONFLICT);
        row.setCityId(input.cityId());
        row.setCenterName(clean(input.name()));
        row.setTimezone(zone(input.timezone()));
        row.setEnabled(input.enabled());
        String url = clean(input.officialUrl());
        if (url != null) validateWebsite(url);
        row.setOfficialUrl(url);
        return view(writer.save(centers, row, input.version(), actor, "EXAM_CENTER"));
    }

    private static void validateWebsite(String url) {
        try {
            URI uri = URI.create(url);
            if (uri.getScheme() == null || uri.getHost() == null || uri.getUserInfo() != null
                    || !Set.of("http", "https").contains(uri.getScheme().toLowerCase(Locale.ROOT)))
                throw new ResponseStatusException(BAD_REQUEST);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(BAD_REQUEST);
        }
    }

    private static String zone(String value) {
        if (!ZONES.contains(value)) throw new ResponseStatusException(BAD_REQUEST, "Unknown time zone");
        return value;
    }

    private Place place(Country c) {
        return new Place(c.getId(), c.getCode(), null, c.names(), null, c.isEnabled(), c.getVersion());
    }

    private Place place(City c) {
        return new Place(c.getId(), null, c.getCountryId(), c.names(), c.getTimezone(), c.isEnabled(), c.getVersion());
    }

    private Center view(ExamCenter c) {
        return new Center(c.getId(), c.getCityId(), c.getCenterName(), c.getOfficialUrl(), c.getTimezone(),
                c.isEnabled(), c.getVersion());
    }
}
