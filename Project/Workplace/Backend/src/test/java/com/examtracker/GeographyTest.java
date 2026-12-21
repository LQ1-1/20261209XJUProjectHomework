package com.examtracker;

import com.examtracker.admin.AdminMapper;
import com.examtracker.common.directory.Names;
import com.examtracker.geography.GeographyService;
import com.examtracker.geography.GeographyService.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import java.util.Locale;

import static com.examtracker.geography.GeographyService.MatchStatus.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "EXAMTRACKER_TEST_DB", matches = "true")
@Transactional
class GeographyTest {
    @Autowired GeographyService geo;
    @Autowired AdminMapper admins;
    @Autowired WebApplicationContext context;
    MockMvc mvc;
    long actor;
    Place de;
    private final Names munich = new Names("慕尼黑", "Munich", "München", "München");

    @BeforeEach
    void init() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        actor = admins.superAdmin().getId();
        de = country("DE");
    }

    private Place country(String code) {
        return geo.countries(false).stream().filter(c -> code.equals(c.code())).findFirst().orElseThrow();
    }

    private Place create(Names names) {
        return geo.saveCity(null, new CityInput(de.id(), names, "Europe/Berlin", true, null), actor);
    }

    @Test
    void noImplicitCreationOrUnconfirmedNationalScope() {
        assertThat(geo.countries(true)).hasSize(249);
        assertThat(geo.resolve(de.id(), "Unlisted", false).status()).isEqualTo(REVIEW_REQUIRED);
        assertThat(geo.resolve(de.id(), null, false).status()).isEqualTo(REVIEW_REQUIRED);
        assertThat(geo.resolve(de.id(), null, true).status()).isEqualTo(NOT_ANNOUNCED);
        assertThat(geo.cities(de.id(), null, false)).isEmpty();
    }

    @Test
    void matchesOnlyWithinCountryAndEscalatesAmbiguity() {
        var city = create(munich);
        var alias = geo.addAlias(city.id(), "Muenchen", actor);
        for (String name : new String[]{"慕尼黑", "Munich", "München", "  muenchen ", "Mu\u0308nchen"}) {
            assertThat(geo.resolve(de.id(), name, false)).isEqualTo(new Resolution(MATCHED, city.id()));
        }
        assertThat(geo.resolve(country("CN").id(), "Muenchen", false).status()).isEqualTo(REVIEW_REQUIRED);
        assertThat(geo.resolve(de.id(), "Munchen", false).status()).isEqualTo(REVIEW_REQUIRED);
        var other = create(new Names(null, "Other", null, null));
        geo.addAlias(other.id(), "Muenchen", actor);
        assertThat(geo.resolve(de.id(), "Muenchen", false).status()).isEqualTo(REVIEW_REQUIRED);
        geo.removeAlias(city.id(), alias.id(), actor);
        assertThat(geo.resolve(de.id(), "Muenchen", false).cityId()).isEqualTo(other.id());
    }

    @Test
    void filterDirectoryReturnsSearchNamesAndOnlyEnabledBranches() throws Exception {
        var city = create(munich);
        geo.addAlias(city.id(), "Muenchen", actor);
        geo.saveCenter(null, new CenterInput(city.id(), "Open", "https://example.org",
                "Europe/Berlin", true, null), actor);
        geo.saveCenter(null, new CenterInput(city.id(), "Closed", null,
                "Europe/Berlin", false, null), actor);
        var other = geo.saveCity(null, new CityInput(de.id(), new Names(null, "Other", null, null),
                "Europe/Berlin", false, null), actor);
        geo.saveCenter(null, new CenterInput(other.id(), "Hidden", null, "Europe/Berlin", true, null), actor);

        String url = "/api/v1/public/geography/filters";
        mvc.perform(get(url)).andExpect(status().isOk())
                .andExpect(jsonPath("$.countries.length()").value(248))
                .andExpect(jsonPath("$.countries[?(@.code == 'CN')]").isEmpty())
                .andExpect(jsonPath("$.cities.length()").value(1))
                .andExpect(jsonPath("$.cities[0].countryId").value(de.id()))
                .andExpect(jsonPath("$.cities[0].names.zh").value("慕尼黑"))
                .andExpect(jsonPath("$.cities[0].aliases[0]").value("Muenchen"))
                .andExpect(jsonPath("$.centers.length()").value(1))
                .andExpect(jsonPath("$.centers[0].cityId").value(city.id()))
                .andExpect(jsonPath("$.centers[0].officialUrl").doesNotExist());
        geo.updateCountry(de.id(), new CountryInput(de.names(), false, de.version()), actor);
        mvc.perform(get(url)).andExpect(jsonPath("$.countries.length()").value(247))
                .andExpect(jsonPath("$.cities").isEmpty()).andExpect(jsonPath("$.centers").isEmpty());
    }

    @Test
    void publicReadHonorsLocaleAndParentAvailability() throws Exception {
        var city = create(munich);
        var center = geo.saveCenter(null, new CenterInput(city.id(), "Center", null, "Europe/Berlin", true, null), actor);
        assertThat(geo.centers(city.id(), true)).containsExactly(center);
        mvc.perform(get("/api/v1/public/geography/cities").param("countryId", String.valueOf(de.id()))
                        .locale(Locale.SIMPLIFIED_CHINESE))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].name").value("慕尼黑"))
                .andExpect(jsonPath("$[0].localName").value("München"));
        mvc.perform(get("/api/v1/admin/geography/countries")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/admin/geography/cities")).andExpect(status().isForbidden());
        geo.updateCountry(de.id(), new CountryInput(de.names(), false, de.version()), actor);
        assertThat(geo.cities(de.id(), null, true)).isEmpty();
        assertThat(geo.centers(city.id(), true)).isEmpty();
        assertThat(geo.resolve(de.id(), "Munich", false).status()).isEqualTo(DISABLED);
    }
}
