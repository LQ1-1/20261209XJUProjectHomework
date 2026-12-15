package com.examtracker;

import com.examtracker.admin.dashboard.DashboardService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static com.examtracker.exam.session.SessionData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "EXAMTRACKER_TEST_DB", matches = "true")
@Transactional
class SessionSearchTest extends SessionFixture {
    @Autowired WebApplicationContext context;
    @Autowired DashboardService dashboard;
    private MockMvc mvc;
    private static final String URL = "/api/v1/public/exams";

    @BeforeEach
    void prepare() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void hitOneWindowButSortAcrossAllWindowsAndReturnAllReferences() throws Exception {
        var first = service.save(null, schedule(city, center, null, day, day.plusDays(2), source,
                slot("early", day.minusDays(24), false), slot("match", day.minusDays(1), false)), actor);
        service.save(null, schedule(city, center, null, day, day.plusDays(2), source + "2"), actor);
        service.save(null, schedule(city, center, null, day.plusDays(1), null, source,
                slot("other", day.minusDays(2), false)), actor);
        mvc.perform(get(URL).param("examFrom", day.plusDays(1).toString())
                        .param("examTo", day.plusDays(1).toString()).param("countryIds", country + ",99999")
                        .param("cityIds", Long.toString(city)).param("registrationFrom", day.minusDays(2).toString())
                        .param("registrationTo", day.minusDays(1).toString()).param("sort", "REGISTRATION_ASC"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].exam.id").value(first.id()))
                .andExpect(jsonPath("$.items[0].windows[0].matched").value(false))
                .andExpect(jsonPath("$.items[0].windows[1].matched").value(true))
                .andExpect(jsonPath("$.items[0].sources.length()").value(2))
                .andExpect(jsonPath("$.facets.countryIds['" + country + "']").value(2))
                .andExpect(jsonPath("$.facets.countryIds['99999']").value(0));
    }

    @Test
    void inheritsOnlyApprovedBatchesAndReplacesEntireChannel() throws Exception {
        var national = service.save(null, schedule(null, null, null, day, null, source,
                slot("a", day.minusDays(20), true), slot("b", day.minusDays(10), true),
                slot("private", null, false)), actor);
        var regional = service.save(null, schedule(city, null, national.id(), day, null, source), actor);
        service.save(null, schedule(city, center, regional.id(), day, null, source + "2",
                slot("b", null, false)), actor);
        assertThat(dashboard.summary().exams()).isOne();
        mvc.perform(get(URL)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].windows.length()").value(2))
                .andExpect(jsonPath("$.items[0].windows[0].inherited").value(true))
                .andExpect(jsonPath("$.items[0].windows[1].inherited").value(false))
                .andExpect(jsonPath("$.items[0].windows[1].startDate").doesNotExist())
                .andExpect(jsonPath("$.items[0].sources.length()").value(2));
        service.save(national.id(), edit(national, day, Status.SCHEDULED, slot("a", day.minusDays(8), true)), actor);
        mvc.perform(get(URL).param("registrationFrom", day.minusDays(8).toString()))
                .andExpect(jsonPath("$.items[0].exam.earliest").value(day.minusDays(8).toString()));
    }

    @Test
    void explicitStatusAndArchiveQueriesAndAdminScope() throws Exception {
        service.save(null, schedule(null, null, null, day.minusYears(1), null, source), actor);
        var cancelled = service.save(null, schedule(city, center, null, day, null, source), actor);
        service.save(cancelled.id(), edit(cancelled, day, Status.CANCELLED), actor);
        mvc.perform(get(URL)).andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.facets.statuses.CANCELLED").value(1));
        mvc.perform(get(URL).param("statuses", "CANCELLED")).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get(URL).param("scope", "HISTORY")).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].freshness").value("ARCHIVED"));
        mvc.perform(get(URL).param("scope", "HISTORY").param("cityIds", String.valueOf(city)))
                .andExpect(jsonPath("$.total").value(0));
        var session = (MockHttpSession) mvc.perform(post("/api/v1/auth/login").with(csrf())
                        .param("username", accounts.superAdmin().getUsername())
                        .param("password", System.getenv("SUPER_ADMIN_PASSWORD")))
                .andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
        mvc.perform(get("/api/v1/admin/exams").session(session).param("scope", "ALL"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2));
    }

    @Test
    void rescheduledCardShowsOriginalDatesWithoutPublishingHiddenRows() throws Exception {
        var initial = service.save(null, schedule(city, center, null, day, day.plusDays(1), source), actor);
        service.save(initial.id(), edit(initial, day.plusDays(7), Status.RESCHEDULED), actor);
        var hidden = new Input(type, null, country, city, center, null, day.plusDays(10), null, null,
                Status.SCHEDULED, false, java.util.List.of(source), java.util.List.of(), null);
        service.save(null, hidden, actor);
        mvc.perform(get(URL)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].exam.originalStart").value(day.toString()))
                .andExpect(jsonPath("$.items[0].exam.originalEnd").value(day.plusDays(1).toString()))
                .andExpect(jsonPath("$.items[0].exam.examDateStart").value(day.plusDays(7).toString()));
    }

    @Test
    void manualRegistrationRequiresAuthenticationAndRejectsInvalidAddresses() throws Exception {
        var session = (MockHttpSession) mvc.perform(post("/api/v1/auth/login").with(csrf())
                        .param("username", accounts.superAdmin().getUsername())
                        .param("password", System.getenv("SUPER_ADMIN_PASSWORD")))
                .andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
        String body = """
                {"countryId":%d,"typeId":%d,"cityId":%d,"examDateStart":"%s","published":true,
                 "sourceUrls":["https://example.org/info"],"status":"SCHEDULED",
                 "windows":[{"slotKey":"main","label":"General","method":"ONLINE",
                    "address":"https://example.org/book","openingMode":"ROLLING","inheritable":false}]}
                """.formatted(country, type, city, day);
        String path = "/api/v1/admin/exams";
        mvc.perform(post(path).with(csrf()).contentType("application/json").content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(path).session(session).with(csrf()).contentType("application/json")
                        .content(body.replace("https://example.org/book", "invalid")))
                .andExpect(status().isBadRequest());
        mvc.perform(post(path).session(session).with(csrf()).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.windows[0].openingMode").value("ROLLING"));
    }

    @Test
    void stablePagesUnknownLastAndSelfExcludingCounts() throws Exception {
        for (int i = 0; i < 11; i++) {
            service.save(null, schedule(city, center, null, day.plusDays(i), null, source,
                    slot("main", i == 0 ? null : day.minusDays(i), false)), actor);
        }
        mvc.perform(get(URL).param("page", "2").param("size", "10").param("sort", "REGISTRATION_DESC"))
                .andExpect(jsonPath("$.total").value(11)).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].exam.examDateStart").value(day.toString()));
        mvc.perform(get(URL).param("countryIds", "99999")).andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.facets.countryIds['" + country + "']").value(11));
        mvc.perform(get(URL).param("size", "101")).andExpect(status().isBadRequest());
    }
}
