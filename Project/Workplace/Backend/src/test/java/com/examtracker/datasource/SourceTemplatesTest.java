package com.examtracker.datasource;

import jakarta.validation.Validation;
import org.junit.jupiter.api.*;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;
import java.util.*;
import static com.examtracker.datasource.SourceData.*;
import static org.assertj.core.api.Assertions.*;

class SourceTemplatesTest {
    private static SourceTemplates templates;
    private static final SourceMapper.Directory DE = new SourceMapper.Directory("DE", "IELTS Academic", "IELTS", true);
    private static final Draft DEFAULTS = new Draft("Name", null, "fixture", 2, null);

    @BeforeAll
    static void load() throws Exception {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            templates = new SourceTemplates(new PathMatchingResourcePatternResolver(),
                    JsonMapper.builder().build(), factory.getValidator());
        }
    }

    @Test
    void templatesAreScopedAndMustMatchTheSelectedVersion() {
        assertThat(templates.available("DE", "IELTS Academic")).hasSize(1);
        assertThat(templates.available("GB", "IELTS Academic")).isEmpty();
        assertThatThrownBy(() -> templates.resolve(new Draft("Old", null, "fixture", 1, null), DE, 1, null))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> templates.resolve(DEFAULTS,
                new SourceMapper.Directory("GB", "IELTS Academic", "IELTS", true), 1, null))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void overridesMergeWithoutEditingDefaultsAndHashesAreStable() {
        var old = templates.resolve(DEFAULTS, DE, 1, null);
        var custom = new Settings(null, null, null, Map.of("date", ".opening"), null, null);
        var merged = templates.resolve(new Draft("Name", null, "fixture", 2, custom), DE, 1, old);
        assertThat(merged.settings().rules()).containsEntry("rows", ".schedule").containsEntry("date", ".opening");
        assertThat(merged.hash()).hasSize(64).isNotEqualTo(old.hash());
        assertThat(merged.targetHash()).isEqualTo(old.targetHash());
        var restored = templates.resolve(DEFAULTS, DE, 1, merged);
        assertThat(restored).isEqualTo(old);
        var manual = new Draft("New", "memo", null, null, old.settings());
        assertThat(templates.resolve(manual, DE, 1, old).hash()).isEqualTo(old.hash());
        assertThat(templates.resolve(manual, DE, 2, old).targetHash()).isNotEqualTo(old.targetHash());
    }

    @Test
    void invalidConfigurationCannotBecomeADraft() {
        for (String url : List.of("file:///tmp/example", "https://name@example.org", "/relative", "http://")) {
            assertThatThrownBy(() -> SourceTemplates.checkUrl(url)).isInstanceOf(ResponseStatusException.class);
        }
        var zone = new Settings(null, null, null, null, null, "Unspecified/Place");
        assertThatThrownBy(() -> templates.resolve(new Draft("Invalid", null, "fixture", 2, zone), DE, 1, null))
                .isInstanceOf(ResponseStatusException.class);
    }
}
