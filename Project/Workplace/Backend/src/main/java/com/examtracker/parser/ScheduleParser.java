package com.examtracker.parser;

import com.examtracker.datasource.SourceData.Settings;
import com.examtracker.datasource.SourceData.Format;
import com.examtracker.datasource.PagePolicy;
import com.examtracker.datasource.adapter.ExamLabel;
import com.examtracker.datasource.adapter.ScheduleAdapter;
import com.examtracker.exam.session.SessionData.*;
import com.examtracker.geography.GeographyService;
import lombok.RequiredArgsConstructor;
import org.jsoup.select.Selector;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;

import java.net.URI;
import java.nio.charset.CharacterCodingException;
import java.time.*;
import java.time.format.*;
import java.time.temporal.ChronoField;
import java.util.*;

import static com.examtracker.parser.ParsedBatch.*;

@Service
@RequiredArgsConstructor
public class ScheduleParser {
    private static final Set<String> WINDOW_KEYS = Set.of("slotKey", "label", "openingMode", "startDate",
            "startTime", "timezone", "method", "address");
    private static final Set<String> ZONES = ZoneId.getAvailableZoneIds();
    private final GeographyService geography;
    private final ParserDirectory directory;

    public ParsedBatch parse(long countryId, long typeId, Settings settings, byte[] bytes) {
        return parsePages(countryId, typeId, settings, List.of(bytes));
    }

    private static List<? extends SourceDocument> rows(SourceDocument doc, Settings settings) {
        return settings.format() == Format.ADAPTER && !settings.rules().containsKey("adapter")
                ? GroupedScheduleAdapter.rows(doc,settings)
                : doc.rows(settings.rules().get("rows"));
    }

    // A positive count authorizes only the next numbered page within the already approved policy.
    public static int pageCount(Settings settings, byte[] bytes, int number) {
        try {
            var policy = PagePolicy.from(settings);
            if (!policy.enabled()) return 1;
            var doc = SourceDocument.read(settings, bytes);
            return checkedCount(settings, policy, doc, rows(doc,settings), number);
        } catch (JacksonException | CharacterCodingException | IllegalArgumentException
                 | Selector.SelectorParseException malformed) {
            return 0;
        }
    }

    private static int checkedCount(Settings settings, PagePolicy policy, SourceDocument doc,
                                    List<? extends SourceDocument> pageRows, int number) {
        var rules = settings.rules();
        if (doc.blocked() || doc.marker(rules.get("blocked"))
                || !Integer.toString(number).equals(doc.value(rules.get("pageNumber")))) return 0;
        var count = doc.value(rules.get("pageCount"));
        if (count == null || !count.matches("[1-9]|10")) return 0;
        int pages = Integer.parseInt(count);
        if (pages < number || pages > policy.maximum()) return 0;
        int size = pageRows.size();
        if (size > 2000 || pages > 1 && size == 0 || completeness(doc,rules,size,number < pages) != null)
            return 0;
        return pages;
    }

    public ParsedBatch parsePages(long countryId, long typeId, Settings settings, List<byte[]> pages) {
        if (pages.isEmpty() || pages.size() > 10 || pages.stream().mapToLong(p -> p.length).sum() > SourceDocument.MAX_BYTES)
            return rejected("PAGE_LIMIT");
        var target = directory.target(countryId, typeId);
        if (target == null || !target.country().equalsIgnoreCase(settings.countryFilter()))
            return rejected("SCOPE_MISMATCH");
        try {
            var rules = settings.rules();
            if (rules.containsKey("adapter") && !ScheduleAdapter.named(rules.get("adapter"))
                    .supports(settings,target.brand(),target.examName())) return rejected("SCOPE_MISMATCH");
            if (!rules.keySet().containsAll(Set.of("rows", "country", "examName", "date")))
                return rejected("MISSING_RULE");
            var mode = ExamLabel.Mode.valueOf(rules.getOrDefault("examLabelMode", "EXACT"));
            if (!mode.supports(target.brand(), target.examName())) return rejected("LABEL_SCOPE_MISMATCH");
            var rows = new ArrayList<SourceDocument>();
            var policy = PagePolicy.from(settings);
            String failure = null;
            for (int i=0; i<pages.size(); i++) {
                byte[] bytes = pages.get(i);
                var doc = SourceDocument.read(settings, bytes);
                if (doc.blocked() || doc.marker(rules.get("blocked"))) return rejected("ACCESS_CHALLENGE");
                var pageRows = rows(doc, settings);
                int count = policy.enabled() ? checkedCount(settings,policy,doc,pageRows,i+1) : 1;
                if (count != pages.size()) return rejected(count > pages.size() ? "MORE_PAGES" : "PAGE_MISMATCH");
                if (rows.size() + pageRows.size() > 2000) return rejected("ROW_LIMIT");
                if (!policy.enabled()) failure = completeness(doc, rules, pageRows.size(), false);
                rows.addAll(pageRows);
            }
            var levels = directory.levels(typeId);
            var dates = new DateTimeFormatterBuilder().appendPattern(settings.datePattern())
                    .parseDefaulting(ChronoField.ERA, 1).toFormatter(Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);
            var entries = new ArrayList<Entry>();
            int windows = 0;
            for (var row : rows) {
                String code = row.value(rules.get("country"));
                if (code == null || !code.matches("[A-Za-z]{2}")) {
                    failure = "UNSCOPED_ROW";
                    continue;
                }
                if (!target.country().equalsIgnoreCase(code)) continue;
                String name = row.value(rules.get("examName"));
                if (name == null) {
                    failure = "UNSCOPED_ROW";
                    continue;
                }
                var label = mode.read(name);
                if (label == null) {
                    failure = "UNKNOWN_EXAM_LABEL";
                    continue;
                }
                if (!target.examName().equals(label.name())) continue;
                var reader = new RowReader(settings, dates);
                var entry = reader.entry(row, countryId, label, levels);
                windows += entry.windows().size();
                if (windows > 5000) return rejected("WINDOW_LIMIT");
                entries.add(entry);
            }
            if (failure == null && !entries.isEmpty() && entries.stream().noneMatch(e -> e.examDateStart() != null))
                failure = "NO_USABLE_DATE";
            return new ParsedBatch(List.copyOf(entries), failure);
        } catch (ScheduleAdapter.MissingSchedule missing) {
            return rejected("GOETHE_NO_SCHEDULE");
        } catch (JacksonException | CharacterCodingException | IllegalArgumentException
                 | DateTimeException | Selector.SelectorParseException malformed) {
            return rejected("INVALID_DOCUMENT_OR_RULE");
        }
    }

    private static String completeness(SourceDocument doc, Map<String,String> rules, int count, boolean more) {
        if (rules.containsKey("next") && doc.marker(rules.get("next")) != more)
            return more ? "MISSING_NEXT" : "MORE_PAGES";
        boolean empty = doc.marker(rules.get("empty"));
        if (empty && count != 0) return "CONTRADICTORY_EMPTY";
        if (rules.containsKey("total") && !Integer.toString(count).equals(doc.value(rules.get("total"))))
            return "COUNT_MISMATCH";
        if (rules.containsKey("complete") && !doc.marker(rules.get("complete"))) return "INCOMPLETE";
        if (empty || rules.containsKey("total") || rules.containsKey("complete") && count > 0) return null;
        return count == 0 ? "UNEXPLAINED_EMPTY" : "UNPROVEN_COMPLETENESS";
    }

    private final class RowReader {
        private final Settings settings;
        private final Map<String,String> rules;
        private final DateTimeFormatter dates;
        private final Set<String> issues = new LinkedHashSet<>();

        RowReader(Settings settings, DateTimeFormatter dates) {
            this.settings = settings;
            this.rules = settings.rules();
            this.dates = dates;
        }

        private String field(SourceDocument row, String key, int limit) {
            String value = row.value(rules.get(key));
            if (value != null && (value.length() > limit || value.chars().anyMatch(Character::isISOControl))) {
                issues.add("INVALID_FIELD_" + key);
                return null;
            }
            return value;
        }

        private LocalDate date(SourceDocument row, String key, boolean required) {
            String value = field(row, key, 100);
            if (value != null) {
                try {
                    var date = LocalDate.parse(value, dates);
                    if (date.getYear() >= 1000 && date.getYear() <= 9999) return date;
                } catch (DateTimeException invalid) {
                    // Keep invalid values distinct from an officially unspecified date.
                }
            }
            if (value != null || required) issues.add("INVALID_DATE_" + key);
            return null;
        }

        private <T extends Enum<T>> T option(SourceDocument row, String key, T fallback) {
            String value = field(row, key, 32);
            if (value == null) return fallback;
            try {
                return Enum.valueOf(fallback.getDeclaringClass(), value.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException unknown) {
                issues.add("UNKNOWN_" + key);
                return fallback;
            }
        }

        Entry entry(SourceDocument row, long countryId, ExamLabel label, List<ParserDirectory.Level> levels) {
            var start = date(row, "date", true);
            var end = date(row, "dateEnd", false);
            if (start != null && end != null) {
                if (end.isBefore(start)) issues.add("REVERSED_RANGE");
                if (end.equals(start)) end = null;
            }
            String level = field(row, "level", 64);
            if (label.level() != null && level != null && !label.level().equals(level))
                issues.add("CONFLICTING_LEVEL");
            String resolvedLevel = label.level() == null ? level : label.level();
            var levelId = levels.stream().filter(l -> l.enabled() && l.name().equals(resolvedLevel))
                    .map(ParserDirectory.Level::id).findFirst().orElse(null);
            if (levelId == null && (resolvedLevel != null || !levels.isEmpty())) issues.add("LEVEL_MISMATCH");
            String city = field(row, "city", 128);
            String center = field(row, "center", 200);
            boolean omitted = row.marker(rules.get("cityOmitted"));
            if (omitted && (city != null || center != null)) issues.add("CONFLICTING_LOCATION");
            var place = geography.resolve(countryId, city, omitted);
            if (place.status() == GeographyService.MatchStatus.REVIEW_REQUIRED) issues.add("UNKNOWN_CITY");
            if (place.status() == GeographyService.MatchStatus.DISABLED) issues.add("DISABLED_LOCATION");
            Long centerId = null;
            if (center != null && place.cityId() != null) {
                var matches = geography.centers(place.cityId(), true).stream().filter(c -> center.equals(c.name())).toList();
                if (matches.size() == 1) centerId = matches.getFirst().id();
                else issues.add("UNKNOWN_CENTER");
            }
            Status status = option(row, "status", Status.SCHEDULED);
            if (status != Status.SCHEDULED) issues.add("STATUS_CHANGE");
            var windows = new ArrayList<Window>();
            if (rules.containsKey("windows") || rules.keySet().stream().anyMatch(WINDOW_KEYS::contains)) {
                var items = rules.containsKey("windows") ? row.rows(rules.get("windows")) : List.of(row);
                if (items.size() > 100) throw new IllegalArgumentException();
                var keys = new HashSet<String>();
                for (var item : items) {
                    var window = window(item, end == null ? start : end);
                    if (!keys.add(window.slotKey())) issues.add("DUPLICATE_SLOT");
                    windows.add(window);
                }
            }
            return new Entry(label.name(), levelId, resolvedLevel, start, end, city, place.cityId(), center, centerId,
                    status, List.copyOf(windows), List.copyOf(issues));
        }

        Window window(SourceDocument item, LocalDate lastDay) {
            String key = field(item, "slotKey", 64);
            String label = field(item, "label", 128);
            if (key == null || !key.matches("[A-Za-z0-9_.-]+") || label == null) issues.add("MISSING_SLOT_IDENTITY");
            LocalDate start = date(item, "startDate", false);
            var opening = option(item, "openingMode", start == null ? Opening.UNKNOWN : Opening.FIXED_DATE);
            if ((opening == Opening.FIXED_DATE) != (start != null)) issues.add("OPENING_MISMATCH");
            if (start != null && lastDay != null && start.isAfter(lastDay)) issues.add("LATE_REGISTRATION");
            LocalTime time = null;
            String raw = field(item, "startTime", 5);
            if (raw != null) {
                if (start != null && raw.matches("([01][0-9]|2[0-3]):[0-5][0-9]")) time = LocalTime.parse(raw);
                else issues.add("INVALID_TIME");
            }
            String zone = field(item, "timezone", 64);
            if (zone == null) zone = settings.timezone();
            else if (!ZONES.contains(zone)) {
                issues.add("INVALID_ZONE");
                zone = null;
            }
            var method = option(item, "method", Method.UNKNOWN);
            String address = field(item, "address", 1024);
            if (address != null) {
                switch (method) {
                    case ONLINE -> address = online(address);
                    case EMAIL -> {
                        if (!address.matches("[^@\\s]+@[^@\\s]+[.][^@\\s]+")) issues.add("INVALID_EMAIL");
                    }
                    case PHONE -> {
                        if (!address.matches("[+()0-9 .-]{3,64}") || !address.matches(".*[0-9].*")) issues.add("INVALID_PHONE");
                    }
                    case UNKNOWN -> issues.add("UNKNOWN_METHOD");
                    default -> { }
                }
            }
            return new Window(key, label, opening, start, time, zone, method, address, false);
        }

        String online(String value) {
            try {
                var source = URI.create(settings.requestUrl());
                var link = source.resolve(value);
                if (link.getHost() != null && link.getUserInfo() == null
                        && Set.of("http","https").contains(link.getScheme().toLowerCase(Locale.ROOT))
                        && link.toString().length() <= 1024) {
                    if (!link.getHost().equalsIgnoreCase(source.getHost())) issues.add("NEW_REGISTRATION_HOST");
                    return link.toString();
                }
            } catch (IllegalArgumentException invalid) {
                // Do not retain invalid links or echo input in errors.
            }
            issues.add("INVALID_LINK");
            return null;
        }
    }
}
