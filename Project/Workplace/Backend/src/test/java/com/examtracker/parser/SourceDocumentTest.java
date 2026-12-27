package com.examtracker.parser;

import com.examtracker.datasource.PagePolicy;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;

import java.nio.charset.CharacterCodingException;

import static com.examtracker.datasource.SourceData.Format.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.*;

class SourceDocumentTest {
    @Test
    void malformedUtf8AndExcessiveInputAreRejectedBeforeParsing() {
        assertThatThrownBy(() -> SourceDocument.read(HTML, new byte[]{(byte)0x80}))
                .isInstanceOf(CharacterCodingException.class);
        assertThatThrownBy(() -> SourceDocument.read(JSON, new byte[PagePolicy.MAX_BYTES + 1]))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void neverFlattenMultipleFieldsOrJsonContainersIntoStoredValues() throws Exception {
        var html = SourceDocument.read(HTML, "<p>A</p><p>B</p>".getBytes(UTF_8));
        assertThatThrownBy(() -> html.value("p")).isInstanceOf(IllegalArgumentException.class);
        var json = SourceDocument.read(JSON, "{\"raw\":{\"x\":1}}".getBytes(UTF_8));
        assertThatThrownBy(() -> json.value("raw")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SourceDocument.read(JSON, "{}{}".getBytes(UTF_8)))
                .isInstanceOf(JacksonException.class);
    }
}
