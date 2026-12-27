package com.examtracker;

import com.examtracker.datasource.SourceService;
import com.examtracker.datasource.adapter.GoetheExamPage;
import com.examtracker.geography.GeographyService.CenterInput;
import com.examtracker.parser.ScheduleParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static com.examtracker.datasource.SourceData.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties="examtracker.collection.enabled=false")
@EnabledIfEnvironmentVariable(named="EXAMTRACKER_TEST_DB", matches="true")
@Transactional
class BerlinScheduleTest extends SessionFixture {
    @Autowired ScheduleParser parser;
    @Autowired SourceService sources;
    private long goethe;
    private Settings settings;

    @BeforeEach
    void setupBerlin() {
        goethe = db.queryForObject("SELECT id FROM exam_type WHERE name='Goethe-Zertifikat'", Long.class);
        geo.saveCenter(null, new CenterInput(city, "Goethe-Institut Berlin", null, "Europe/Berlin", true, null), actor);
        settings = sources.available(country, goethe).stream().filter(t -> t.id().equals("goethe.de.berlin.b1"))
                .findFirst().orElseThrow().defaults();
    }

    @Test
    void readsOnlyCompleteAdultB1EventsAndNeverUsesOfferDates() {
        var page = """
            <script type="application/ld+json">{"@type":"BreadcrumbList"}</script>
            <script type="application/ld+json">{"@context":"https://schema.org","@graph":[
              {"@type":"Place","@id":"BASEort/ber.html#place","address":{"addressCountry":"DE","addressLocality":"Berlin"}},
              {"@type":"EducationalOrganization","@id":"BASEort/ber.html#organization","name":"Goethe-Institut Berlin",
               "location":{"@id":"BASEort/ber.html#place"}},
              {"@type":"ItemList","@id":"PAGE#exam-dates-erwachsene","numberOfItems":1,
               "itemListElement":[{"@type":"ListItem","item":{"@id":"PAGE#adult"}}]},
              {"@type":"EducationEvent","@id":"PAGE#youth","audience":{"audienceType":"Jugendliche"}},
              {"@type":"EducationEvent","@id":"PAGE#adult","audience":{"audienceType":"Erwachsene"},
               "about":{"@id":"BASEkur.html#credential-goethe-zertifikat-b1"},"educationalLevel":"B1",
               "location":{"@id":"BASEort/ber.html#place"},"eventStatus":"https://schema.org/EventScheduled",
               "startDate":"2031-05-04","endDate":"2031-05-04",
               "offers":[{"@type":"Offer","name":"Gesamtprüfung","validFrom":"2030-12-01","validThrough":"2031-04-30"}]}
            ]}</script>
            """.replace("BASE","https://www.goethe.de/ins/de/de/").replace("PAGE", settings.requestUrl());
        var result = parser.parse(country, goethe, settings, page.getBytes(UTF_8));
        assertThat(result.complete()).isTrue();
        assertThat(result.validCount()).isOne();
        assertThat(result.rows()).singleElement().satisfies(row -> {
            assertThat(row.levelName()).isEqualTo("B1");
            assertThat(row.examDateStart()).isEqualTo(LocalDate.of(2031,5,4));
            assertThat(row.windows()).isEmpty();
            assertThat(row.centerName()).isEqualTo("Goethe-Institut Berlin");
        });
        for (var bad : List.of(page.replace("Items\":1","Items\":2"), page.replace("Erwachsene","Jugendliche"),
                page.replace("DE\"","FR\""), page.replace("Gesamtprüfung","Einzelmodul"),
                page.replace("EventScheduled","EventCancelled"), page.replace("B1","B2"),
                page.replace("2031-05-04","2031-02-31"), page.replace("#adult\"}}", "#missing\"}}"),
                page.replace("#youth", "#adult"), "<input type=password>" + page, "<table></table>")) {
            assertThat(parser.parse(country, goethe, settings, bad.getBytes(UTF_8)).outcome()).isEqualTo(Outcome.FAILED);
        }
    }

    @Test
    @EnabledIfSystemProperty(named="berlin.sample", matches=".+")
    void replayDecember23Snapshot() throws Exception {
        byte[] sample = Files.readAllBytes(Path.of(System.getProperty("berlin.sample")));
        var old = new Settings(settings.requestUrl(), "DE", Format.HTML, Map.of(
                "rows","table tbody tr","total",".total","country",".country",
                "examName",".exam-name","date","time::attr(datetime)"),"uuuu-MM-dd",null);
        var before = parser.parse(country, goethe, old, sample);
        assertThat(before.failure()).isEqualTo("UNSCOPED_ROW");
        assertThat(before.rows()).isEmpty();
        var after = parser.parse(country, goethe, settings, sample);
        var generic = GoetheExamPage.settings(settings.requestUrl(), "DE");
        assertThat(parser.parse(country, goethe, generic, sample)).isEqualTo(after);
        assertThat(after.failure()).isNull();
        assertThat(after.rows()).hasSize(26);
        assertThat(after.validCount()).isEqualTo(26);
        var dates = after.rows().stream().map(r -> r.examDateStart()).sorted().toList();
        assertThat(dates).doesNotHaveDuplicates();
        assertThat(dates.getFirst()).isEqualTo(LocalDate.of(2027,1,13));
        assertThat(dates.getLast()).isEqualTo(LocalDate.of(2027,5,19));
    }
}
