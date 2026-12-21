package com.examtracker;

import com.examtracker.admin.AdminMapper;
import com.examtracker.common.directory.Names;
import com.examtracker.exam.catalog.CatalogService;
import com.examtracker.exam.session.SessionService;
import com.examtracker.geography.GeographyService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import java.time.*;
import java.util.List;
import static com.examtracker.exam.session.SessionData.*;

abstract class SessionFixture {
    @Autowired SessionService service;
    @Autowired GeographyService geo;
    @Autowired CatalogService catalog;
    @Autowired AdminMapper accounts;
    @Autowired JdbcTemplate db;
    long actor, country, city, center, type;
    final LocalDate day = LocalDate.now(ZoneOffset.UTC).plusMonths(3);
    final String source = "https://example.org/schedule";

    @BeforeEach
    void setupSession() {
        actor = accounts.superAdmin().getId();
        country = geo.countries(true).stream().filter(c -> c.code().equals("DE")).findFirst().orElseThrow().id();
        city = geo.saveCity(null, new GeographyService.CityInput(country,
                new Names("柏林", "Berlin", "Berlin", "Berlin"), "Europe/Berlin", true, null), actor).id();
        center = geo.saveCenter(null, new GeographyService.CenterInput(city, "Test", null,
                "Europe/Berlin", true, null), actor).id();
        type = catalog.list(true).types().stream().filter(t -> t.name().equals("IELTS Academic"))
                .findFirst().orElseThrow().id();
        // Exercise the legacy IELTS fixture inside the test transaction only.
        db.update("INSERT INTO supported_exam_type VALUES(?)", type);
    }

    Window slot(String key, LocalDate date, boolean inheritable) {
        return new Window(key, key, date == null ? Opening.NOT_ANNOUNCED : Opening.FIXED_DATE,
                date, null, null, Method.ONLINE, null, inheritable);
    }

    Input schedule(Long cityId, Long centerId, Long parent, LocalDate start, LocalDate end,
                   String url, Window... windows) {
        return new Input(type, null, country, cityId, centerId, parent, start, end, "Europe/Berlin",
                Status.SCHEDULED, true, List.of(url), List.of(windows), null);
    }

    Input edit(Detail current, LocalDate start, Status status, Window... windows) {
        var d = current.data();
        return new Input(d.typeId(), d.levelId(), country, d.cityId(), d.centerId(), d.parentSessionId(),
                start, null, d.timezone(), status, true, d.sourceUrls(), List.of(windows), d.version());
    }
}
