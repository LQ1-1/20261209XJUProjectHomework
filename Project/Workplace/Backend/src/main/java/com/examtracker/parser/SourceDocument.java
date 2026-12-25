package com.examtracker.parser;

import com.examtracker.datasource.PagePolicy;
import com.examtracker.datasource.SourceData.Format;
import com.examtracker.datasource.SourceData.Settings;
import com.examtracker.datasource.adapter.ScheduleAdapter;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

import static com.examtracker.common.directory.Names.clean;

// Select only explicitly mapped scalar fields. Never return markup, JSON objects, or response excerpts.
interface SourceDocument {
    List<? extends SourceDocument> rows(String path);
    String value(String path);
    boolean marker(String path);
    boolean blocked();

    static SourceDocument read(Settings settings, byte[] input) throws CharacterCodingException {
        String adapter = settings.rules().get("adapter");
        if (adapter != null) {
            var doc = (Html) read(Format.HTML,input);
            if (doc.blocked()) return doc;
            return new Json(ScheduleAdapter.named(adapter).extract(doc.element(), settings));
        }
        var format = settings.format() == Format.ADAPTER
                ? Format.valueOf(settings.rules().getOrDefault("adapterFormat", "INVALID")) : settings.format();
        return read(format, input);
    }

    static SourceDocument read(Format format, byte[] input) throws CharacterCodingException {
        if (input.length == 0 || input.length > PagePolicy.MAX_BYTES) throw new IllegalArgumentException();
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(input)).toString();
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        return switch (format) {
            case HTML -> new Html(Jsoup.parse(text));
            case JSON -> new Json(Json.MAPPER.readTree(text));
            case ADAPTER -> throw new IllegalArgumentException("Adapter requires HTML or JSON input settings");
        };
    }

    record Html(Element element) implements SourceDocument {
        private static final Pattern ATTRIBUTE = Pattern.compile("^(.*)::attr\\(([a-zA-Z][a-zA-Z0-9_-]*)\\)$");

        private static String css(String selector) {
            // Limit rules to structural selectors, with no regex or nested pseudo-selector evaluation.
            if (selector == null || selector.isBlank() || selector.contains("(") || selector.length() > 256)
                throw new IllegalArgumentException();
            return selector;
        }

        public List<Html> rows(String path) {
            return element.select(css(path)).stream().map(Html::new).toList();
        }

        public String value(String path) {
            if (path == null) return null;
            var match = ATTRIBUTE.matcher(path);
            boolean attribute = match.matches();
            String selector = attribute ? match.group(1) : path;
            var matches = selector.isEmpty() ? List.of(element) : element.select(css(selector));
            if (matches.isEmpty()) return null;
            if (matches.size() != 1) throw new IllegalArgumentException();
            var field = matches.getFirst();
            return clean(attribute ? field.attr(match.group(2)) : field.text());
        }

        public boolean marker(String path) {
            return path != null && element.selectFirst(css(path)) != null;
        }

        public boolean blocked() {
            return marker("input[type=password], [id*=captcha], [class*=captcha], iframe[src*=captcha], form[action*=login]");
        }
    }

    record Json(JsonNode node) implements SourceDocument {
        private static final JsonMapper MAPPER = JsonMapper.builder()
                .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .build();

        private JsonNode at(String path) {
            if (path.startsWith("/")) return node.at(path);
            if (path.equals("$")) return node;
            var current = node;
            for (var key : path.split("\\.")) current = current.path(key);
            return current;
        }

        public List<Json> rows(String path) {
            if (path == null) throw new IllegalArgumentException();
            var array = at(path);
            if (!array.isArray()) throw new IllegalArgumentException();
            return array.valueStream().map(Json::new).toList();
        }

        public String value(String path) {
            if (path == null) return null;
            var field = at(path);
            if (field.isMissingNode() || field.isNull()) return null;
            if (!field.isValueNode()) throw new IllegalArgumentException();
            return clean(field.asString());
        }

        public boolean marker(String path) {
            if (path == null) return false;
            var value = at(path);
            if (value.isMissingNode() || value.isNull()) return false;
            if (!value.isBoolean()) throw new IllegalArgumentException();
            return value.booleanValue();
        }

        public boolean blocked() {
            for (String key : List.of("captcha", "loginRequired", "requiresLogin", "error")) {
                var value = node.path(key);
                if (!value.isMissingNode() && !value.isNull() && !(value.isBoolean() && !value.booleanValue())) return true;
            }
            return false;
        }
    }
}
