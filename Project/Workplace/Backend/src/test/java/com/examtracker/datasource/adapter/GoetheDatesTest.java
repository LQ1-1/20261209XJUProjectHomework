package com.examtracker.datasource.adapter;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.*;

class GoetheDatesTest {
    private static final String URL = "https://www.goethe.de/ins/fr/fr/m/sta/par/prf/gzb2.cfm";
    private static final String HTML = """
        <script type="application/ld+json">{"@context":"https://schema.org/","@type":"ItemList",
          "numberOfItems":1,"itemListElement":[{
            "@type":"EducationEvent","name":"Goethe-Zertifikat B2","educationalLevel":"B2",
            "audience":{"audienceType":"Adultes"},"eventStatus":"https://schema.org/EventScheduled",
            "location":{"@type":"Place","address":{"addressCountry":"FR","addressLocality":"Paris"},
              "name":"Goethe-Institut Paris"},
            "startDate":"2031-01-31","offers":{"@type":"Offer","name":"Examen complet"}
          }]}</script>
        """;

    private JsonNode extract(String html) {
        return ScheduleAdapter.named("GOETHE_DATES").extract(Jsoup.parse(html), GoetheExamPage.settings(URL,"FR"));
    }

    @Test void readsInlineEventsWithoutGermanLabelsOrVenueIds() {
        var item = extract(HTML).at("/items/0");
        assertThat(item.path("level").asString()).isEqualTo("B2");
        assertThat(item.path("date").asString()).isEqualTo("2031-01-31");
        assertThat(item.path("country").asString()).isEqualTo("FR");
        assertThat(item.path("city").asString()).isEqualTo("Paris");
        assertThat(item.path("center").asString()).isEqualTo("Goethe-Institut Paris");
    }

    @Test void rejectsIncompleteOrAmbiguousInventories() {
        assertThatThrownBy(() -> extract(HTML.replace("Adultes","Adolescents")))
                .isInstanceOf(ScheduleAdapter.MissingSchedule.class);
        assertThatThrownBy(() -> extract(HTML.replace("Examen complet","Lecture")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> extract(HTML + HTML)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> extract(HTML.replace("OfItems\":1", "OfItems\":0")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
