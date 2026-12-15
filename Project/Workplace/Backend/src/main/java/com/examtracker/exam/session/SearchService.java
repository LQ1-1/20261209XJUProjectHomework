package com.examtracker.exam.session;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

import static com.examtracker.exam.session.SearchMapper.*;
import static com.examtracker.exam.session.SessionData.*;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
class SearchService {
    private final SearchMapper mapper;
    private final Clock clock;

    record Page(long total, int page, int size, List<Card> items, Map<String,Map<String,Long>> facets) {}
    record Card(Row exam, boolean archived, String freshness, List<Batch> windows, List<Source> sources) {}
    record Source(String url, Instant lastVerifiedAt, boolean stale) {}
    record Batch(String slotKey, String label, Opening openingMode, LocalDate startDate, LocalTime startTime,
                 String timezone, Method method, String address, boolean inherited, boolean matched) {}

    public Page search(Search query, boolean admin) {
        Instant now = clock.instant();
        var facets = new LinkedHashMap<String,Map<String,Long>>();
        if (!admin) {
            for (var dimension : SearchSql.Dimension.values()) {
                var counts = new TreeMap<String,Long>();
                for (var f : mapper.facet(query, now, dimension)) counts.put(f.optionKey(), f.total());
                for (var option : Optional.ofNullable(dimension.values(query)).orElse(List.of()))
                    counts.putIfAbsent(String.valueOf(option), 0L);
                facets.put(dimension.parameter, counts);
            }
        }

        long total = mapper.count(query, now, admin);
        if (query.offset() >= total) return new Page(total, query.page(), query.size(), List.of(), facets);
        var rows = mapper.page(query, now, admin, query.offset());
        var ids = rows.stream().map(Row::id).toList();
        var windows = mapper.windows(ids);
        var bySession = windows.stream().collect(Collectors.groupingBy(Registration::targetId));
        var originIds = new LinkedHashSet<>(ids);
        windows.forEach(w -> originIds.add(w.sessionId()));
        var references = mapper.citations(List.copyOf(originIds), admin).stream()
                .collect(Collectors.groupingBy(Citation::sessionId));
        long manualDays = mapper.reviewDays();
        var cards = new ArrayList<Card>();
        for (var row : rows) {
            boolean archived = !row.archiveAt().isAfter(now);
            var batches = new ArrayList<Batch>();
            var origins = new LinkedHashSet<Long>();
            origins.add(row.id());
            for (var w : bySession.getOrDefault(row.id(), List.of())) {
                origins.add(w.sessionId());
                batches.add(new Batch(w.slotKey(), w.label(), w.openingMode(), w.startDate(), w.startTime(),
                        w.timezone(), w.method(), w.address(), w.sessionId() != row.id(), query.matches(w.startDate())));
            }
            boolean pending = false;
            var sources = new LinkedHashMap<String, Source>();
            for (var origin : origins) {
                for (var ref : references.getOrDefault(origin, List.of())) {
                    pending |= ref.pending();
                    Instant threshold = now.minus(ref.intervalDays() == null ? manualDays : ref.intervalDays(), ChronoUnit.DAYS);
                    var source = new Source(ref.url(), ref.verifiedAt(), !archived && ref.verifiedAt().isBefore(threshold));
                    sources.merge(ref.url(), source, (a, b) -> a.lastVerifiedAt().isAfter(b.lastVerifiedAt()) ? a : b);
                }
            }
            boolean stale = sources.values().stream().anyMatch(Source::stale);
            cards.add(new Card(row, archived, archived ? "ARCHIVED" : pending ? "PENDING_REVIEW" : stale ? "STALE" : "FRESH",
                    batches, List.copyOf(sources.values())));
        }
        return new Page(total, query.page(), query.size(), cards, facets);
    }
}
