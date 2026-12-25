package com.examtracker;

import com.examtracker.common.directory.Names;
import com.examtracker.collector.CollectionProcessor;
import com.examtracker.datasource.SourceData.Permit;
import com.examtracker.datasource.SourceData.Purpose;
import com.examtracker.datasource.SourceData.Outcome;
import com.examtracker.datasource.adapter.GoetheExamPage;
import com.examtracker.geography.GeographyService.*;
import com.examtracker.parser.ParsedBatch;
import com.examtracker.parser.ScheduleParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties="examtracker.collection.enabled=false")
@EnabledIfEnvironmentVariable(named="EXAMTRACKER_TEST_DB", matches="true")
@Transactional
class GoetheScheduleTest extends SessionFixture {
    // Synthetic UK schedule. No network calls or real UK exam dates.
    private static final String URL = "https://www.goethe.de/ins/gb/en/m/spr/prf/gzb1.cfm";
    private static final String PAGE = """
        <script type="application/ld+json">{"@context":"https://schema.org","@graph":[
          {"@type":"Place","@id":"#place","name":"London","address":{"addressLocality":"London","addressCountry":"GB"}},
          {"@type":"EducationalOrganization","name":"Goethe-Institut London","location":{"@id":"#place"}},
          {"@type":"ItemList","@id":"https://www.goethe.de/ins/gb/en/spr/prf/gzb1.cfm#exam-dates-adults","numberOfItems":2,
           "itemListElement":[{"@type":"ListItem","item":{"@id":"#one"}},{"@type":"ListItem","item":{
             "@id":"#two","@type":"EducationEvent","educationalLevel":{"termCode":"B1"},"name":"Goethe-Zertifikat B1",
             "audience":{"audienceType":"Adults"},"eventStatus":"https://schema.org/EventScheduled",
             "startDate":"2031-05-04","location":{"@type":"Place","name":"Goethe-Institut Glasgow",
             "address":{"addressLocality":"Glasgow","addressCountry":{"name":"GB"}}},
             "offers":{"@type":"Offer","name":"Full exam"}}}]},
          {"@type":"ItemList","@id":"#youth","numberOfItems":1,"itemListElement":[{"@type":"ListItem","item":{"@id":"#teen"}}]},
          {"@id":"#teen","@type":"EducationEvent","audience":{"audienceType":"Young people"}},
          {"@id":"#one","@type":"EducationEvent","educationalLevel":"B1","audience":{"audienceType":"Adults"},
           "about":{"@id":"#credential-goethe-zertifikat-b1"},"location":{"@id":"#place"},
           "eventStatus":"https://schema.org/EventScheduled","startDate":"2031-05-04T00:30:00+01:00","endDate":"2031-05-05",
           "offers":[{"@type":"Offer","name":"Reading"},{"@type":"Offer","name":"Full examination","validFrom":"2030-12-01"}]}
        ]}</script>
        """;
    @Autowired ScheduleParser parser;
    @Autowired CollectionProcessor processor;
    long gb, goethe;

    @BeforeEach
    void setupUK() {
        gb = db.queryForObject("SELECT id FROM country WHERE code='GB'", Long.class);
        goethe = db.queryForObject("SELECT id FROM exam_type WHERE name='Goethe-Zertifikat'", Long.class);
    }

    private void addCenter(String name) {
        var city = geo.saveCity(null, new CityInput(gb, new Names(null,name,null,null),"Europe/London",true,null), actor);
        geo.saveCenter(null, new CenterInput(city.id(), "Goethe-Institut " + name, null, "Europe/London",true,null), actor);
    }

    private ParsedBatch parse(String url, String page) {
        return parser.parse(gb, goethe, GoetheExamPage.settings(url, "GB"), page.getBytes(UTF_8));
    }

    @Test
    void keepsSameDayAcrossCentresAndUsesLocalCalendarDates() {
        var unknown = parse(URL, PAGE);
        assertThat(unknown.rows()).hasSize(2).allSatisfy(r -> assertThat(r.issues()).contains("UNKNOWN_CITY"));
        addCenter("London");
        addCenter("Glasgow");
        for (String code : List.of("a1","a2","b1","b2","c1","c2","sd1","sd2")) {
            String level = code.replace("sd", "a");
            String url = URL.replace("gzb1", "gz" + code);
            String html = PAGE.replace("gzb1", "gz" + code).replace("B1", level.toUpperCase(Locale.ROOT))
                    .replace("zertifikat-b1", "zertifikat-" + level);
            var result = parse(url, html);
            assertThat(result.failure()).as(code).isNull();
            assertThat(result.validCount()).isEqualTo(2);
            assertThat(result.rows()).extracting(ParsedBatch.Entry::cityName).containsExactly("London","Glasgow");
            assertThat(result.rows()).allSatisfy(row -> {
                assertThat(row.levelName()).isEqualToIgnoringCase(level);
                assertThat(row.examDateStart()).hasToString("2031-05-04");
                assertThat(row.centerName()).isEqualTo("Goethe-Institut " + row.cityName());
                assertThat(row.windows()).isEmpty();
            });
            assertThat(result.rows().getFirst().examDateEnd()).hasToString("2031-05-05");
            assertThat(result.rows().getLast().examDateEnd()).isNull();
        }
    }

    private CollectionProcessor.Result online(String html) {
        var permit = new Permit(Purpose.ONLINE_TEST, 1, 1, 1, 1, gb, goethe, 1,
                GoetheExamPage.settings(URL, "GB"), "test", 1, 1);
        return processor.processWithDetails(1, permit, List.of(html.getBytes(UTF_8)), phase -> {
            throw new AssertionError("Online preview cannot stage records");
        });
    }

    @Test
    void distinguishesMissingDatesFromMissingDirectoryEntries() {
        var unavailable = online("<main>Internal Server Error, please try again.</main>");
        assertThat(unavailable.outcome()).isEqualTo(Outcome.FAILED);
        assertThat(unavailable.failure()).isEqualTo(CollectionProcessor.Failure.GOETHE_NO_SCHEDULE);
        assertThat(online(PAGE).failure()).isEqualTo(CollectionProcessor.Failure.UNRESOLVED_LOCATION);
        addCenter("London");
        addCenter("Glasgow");
        assertThat(online(PAGE).outcome()).isEqualTo(Outcome.RECORDS);
    }

    @Test
    void neverReportsMissingPartialOrContradictoryDataAsComplete() {
        assertThat(parse(URL, "<div>Loading dates...</div>").failure()).isEqualTo("GOETHE_NO_SCHEDULE");
        assertThat(parse(URL, PAGE.replace("Adults","Teens")).failure()).isEqualTo("GOETHE_NO_SCHEDULE");
        assertThat(parse(URL, "<input type=password>" + PAGE).failure()).isEqualTo("ACCESS_CHALLENGE");
        assertThat(parse(URL.replace("/gb/", "/fr/"), PAGE).failure()).isEqualTo("SCOPE_MISMATCH");
        for (String bad : List.of(PAGE.replace("GB", "US"), PAGE.replace("B1", "B2"), PAGE.replace("Full exam", "Writing"),
                PAGE.replace("Goethe-Zertifikat B1","IELTS B1"), PAGE.replace("Items\":2", "Items\":3"),
                PAGE.replace("EventScheduled", "EventCancelled"), PAGE.replace("2031-05-05", "2031-05-01"),
                PAGE.replace("2031-05-04","2031-02-29"), PAGE.replace("#two", "#one"),
                PAGE.replace("#one\"}}", "#missing\"}}"), PAGE.replace("Glasgow","London"),
                PAGE.replace("zertifikat-b1", "zertifikat-b2"), PAGE.replace("\"GB\"", "null"))) {
            var result = parse(URL, bad);
            assertThat(result.outcome()).isEqualTo(Outcome.FAILED);
            assertThat(result.rows()).isEmpty();
        }
    }
}
