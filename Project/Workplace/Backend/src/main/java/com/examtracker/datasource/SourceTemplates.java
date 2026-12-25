package com.examtracker.datasource;

import com.examtracker.datasource.adapter.ExamLabel;
import com.examtracker.datasource.adapter.GoetheExamPage;
import com.examtracker.datasource.adapter.ScheduleAdapter;
import jakarta.validation.Validator;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static com.examtracker.datasource.SourceData.*;

@Component
class SourceTemplates {
    private final Map<String, Template> catalog = new TreeMap<>();
    private final ObjectMapper json;

    SourceTemplates(ResourcePatternResolver resources, ObjectMapper json, Validator validator) throws IOException {
        this.json = json;
        for (String country : Locale.getISOCountries()) {
            if ("CN".equals(country)) continue;
            var candidate = GoetheExamPage.template(country);
            catalog.put(candidate.id(), candidate);
        }
        var options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        var yaml = new Yaml(new SafeConstructor(options));
        for (String suffix : List.of("yml", "yaml")) {
            for (var file : resources.getResources("classpath*:templates/datasource/**/*." + suffix)) {
                try (var in = file.getInputStream()) {
                    Object data = yaml.load(in);
                    var template = json.convertValue(data, Template.class);
                    if (template == null || !validator.validate(template).isEmpty()
                            || catalog.putIfAbsent(template.id(), template) != null)
                        throw new IllegalStateException("Invalid or duplicate source template: " + file.getFilename());
                    validate(template.defaults());
                }
            }
        }
    }

    List<Template> available(String country, String examType) {
        return catalog.values().stream().filter(t -> t.countries().contains(country)
                && t.examTypes().contains(examType)).toList();
    }

    Template find(String id) {
        return id == null ? null : catalog.get(id);
    }

    Snapshot resolve(Draft input, SourceMapper.Directory directory, long scopeId, Snapshot previous, String citation) {
        Settings settings = input.custom();
        Settings defaults = null;
        if (input.templateId() != null) {
            var template = find(input.templateId());
            if (template == null || !Objects.equals(template.version(), input.templateVersion())
                    || !template.countries().contains(directory.country())
                    || !template.examTypes().contains(directory.examType()))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Template unavailable or changed");
            defaults = template.defaults();
            if ("GOETHE_DATES".equals(defaults.rules().get("adapter"))) {
                var page = GoetheExamPage.from(citation);
                if (page == null || !directory.country().equals(page.country())) throw invalid();
                defaults = GoetheExamPage.settings(page.url(), page.country());
            }
            settings = merge(defaults, settings);
        } else if (input.templateVersion() != null) {
            throw invalid();
        }
        validate(settings);
        if (!matchesExam(settings, directory)) throw invalid();
        if (settings.rules().containsKey("adapter") && !settings.equals(defaults))
            throw invalid();
        // Keep the request URL verbatim, including parameter order. B06 owns request deduplication.
        String target = digest(PagePolicy.from(settings).target(scopeId, settings));
        String hash = digest(List.of(target, settings));
        Long permission = previous != null && target.equals(previous.targetHash()) ? previous.permissionId() : null;
        TestResult test = previous != null && hash.equals(previous.hash()) ? previous.onlineTest() : null;
        return new Snapshot(input, settings, target, hash, permission, test);
    }

    private String digest(Object value) {
        try {
            var data = json.writeValueAsString(value).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static Settings merge(Settings base, Settings custom) {
        if (custom == null) return base;
        var rules = new TreeMap<>(base.rules());
        if (custom.rules() != null) rules.putAll(custom.rules());
        return new Settings(custom.requestUrl() == null ? base.requestUrl() : custom.requestUrl(),
                custom.countryFilter() == null ? base.countryFilter() : custom.countryFilter(),
                custom.format() == null ? base.format() : custom.format(), rules,
                custom.datePattern() == null ? base.datePattern() : custom.datePattern(),
                custom.timezone() == null ? base.timezone() : custom.timezone());
    }

    boolean currentTarget(long scopeId, Snapshot snapshot) {
        try {
            var settings = snapshot.settings();
            return digest(PagePolicy.from(settings).target(scopeId,settings)).equals(snapshot.targetHash());
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    static boolean matchesExam(Settings settings, SourceMapper.Directory directory) {
        try {
            if (settings.rules().containsKey("adapter"))
                return ScheduleAdapter.named(settings.rules().get("adapter"))
                        .supports(settings,directory.brand(),directory.examType());
            return ExamLabel.Mode.valueOf(settings.rules().getOrDefault("examLabelMode", "EXACT"))
                    .supports(directory.brand(), directory.examType());
        } catch (IllegalArgumentException unknown) {
            return false;
        }
    }

    static void checkUrl(String url) {
        try {
            URI uri = URI.create(url);
            if (uri.getHost() != null && uri.getRawUserInfo() == null && uri.getRawFragment() == null
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    && uri.getPort() != 0 && uri.getPort() <= 65535) return;
        } catch (IllegalArgumentException ignored) {
            // Do not echo the supplied URL.
        }
        throw invalid();
    }

    private static void validate(Settings s) {
        if (s == null || s.requestUrl() == null || s.format() == null || s.rules() == null
                || s.rules().isEmpty() || s.rules().size() > 100 || s.countryFilter() == null
                || s.countryFilter().isBlank() || s.datePattern() == null || s.datePattern().isBlank()) throw invalid();
        checkUrl(s.requestUrl());
        if (s.timezone() != null && !ZoneId.getAvailableZoneIds().contains(s.timezone())) throw invalid();
        try {
            var rules = s.rules();
            if (rules.containsKey("adapter")) {
                ScheduleAdapter.named(rules.get("adapter"));
                if (s.format() != Format.ADAPTER || PagePolicy.from(s).enabled()) throw invalid();
            } else if (s.format() == Format.ADAPTER) {
                if (!rules.keySet().containsAll(Set.of("adapterFormat","groups","rows","country","examName","date"))
                        || !Set.of("HTML","JSON").contains(rules.get("adapterFormat"))
                        || rules.get("date").startsWith("group:")) throw invalid();
            } else if (rules.containsKey("groups") || rules.containsKey("adapterFormat")) throw invalid();
            if (PagePolicy.from(s).enabled() && (!rules.keySet().containsAll(Set.of("rows","country","examName","date"))
                    || !rules.containsKey("total") && !rules.containsKey("complete"))) throw invalid();
            DateTimeFormatter.ofPattern(s.datePattern(), Locale.ROOT);
        } catch (IllegalArgumentException badPattern) {
            throw invalid();
        }
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid source configuration");
    }
}
