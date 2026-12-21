package com.examtracker.datasource;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.assertj.core.api.Assertions.*;

class SourceLinksTest {
    @Test void normalizeAndValidate() {
        assertThat(SourceIntake.normalize("http://GOETHE.de/ins/de/de/prf?place=x&page=1"))
                .isEqualTo("https://www.goethe.de/ins/de/de/prf?place=x&page=1");
        for (String url : new String[]{"https://www.goethe.de/ins/cn/en/", "https://www.goethe.de/ins/%63n/de/",
                "https://www.goethe.de.example.com/ins/sg", "https://ielts.org/", "https://a@goethe.de/"}) {
            assertThatThrownBy(() -> SourceIntake.normalize(url)).isInstanceOf(ResponseStatusException.class);
        }
    }
}
