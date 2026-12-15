package com.examtracker.review;

import com.examtracker.exam.session.SessionService;
import com.examtracker.parser.ParsedBatch.Entry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.*;

import static com.examtracker.exam.session.SessionData.*;
import static com.examtracker.review.ReviewData.*;

@Component
@RequiredArgsConstructor
class PublicationService {
    private final SessionService sessions;
    private final ReviewMapper db;
    private final ReviewQueue queue;
    private final Clock clock;

    record Identity(Long level, Long city, Long center, LocalDate start, LocalDate end) {
        Identity(Entry e) { this(e.levelId(),e.cityId(),e.centerId(),e.examDateStart(),e.examDateEnd()); }
    }
    record Analysis(Map<Identity,List<Row>> groups, Map<Identity,Long> matches, List<Citation> missing, int base) {}

    Analysis analyze(Batch b, List<Row> rows) {
        var groups = new LinkedHashMap<Identity,List<Row>>();
        var matches = new LinkedHashMap<Identity,Long>();
        for (var row : rows) {
            var e = row.data();
            var identity = new Identity(e);
            groups.computeIfAbsent(identity, ignored -> new ArrayList<>()).add(row);
            // An unresolved location/level is not a national or ungraded session.
            if (e.examDateStart() != null && (e.cityName() == null || e.cityId() != null)
                    && (e.centerName() == null || e.centerId() != null)
                    && (e.levelName() == null || e.levelId() != null) && !e.issues().contains("UNKNOWN_CITY")) {
                var match = db.match(b, e);
                if (match != null) matches.put(identity, match);
            }
        }
        var baseline = db.tracked(b.verificationId(), clock.instant());
        var present = new HashSet<>(matches.values());
        return new Analysis(groups, matches, baseline.stream().filter(c -> !present.contains(c.sessionId())).toList(),
                baseline.size());
    }

    void apply(Batch b, Analysis a, String zone, Long actor) {
        var duplicates = new ArrayList<Long>();
        for (var group : a.groups().entrySet()) {
            Long id = a.matches().get(group.getKey());
            var current = id == null ? null : sessions.get(id);
            if (current != null && !current.archiveAt().isAfter(clock.instant())) continue;
            var valid = new ArrayList<Row>();
            for (var row : group.getValue()) {
                if (row.valid()) valid.add(row);
                else queue.row(b,row,id,current == null ? null : current.data().version(),"ROW_REQUIRES_REVIEW");
            }
            if (valid.isEmpty()) continue;
            var first = valid.getFirst();
            var e = first.data();
            var windows = new TreeMap<String,Window>();
            String reason = null;
            if (valid.size() > 1 && e.centerId() == null) reason = "AMBIGUOUS_DUPLICATE";
            for (var row : valid) {
                for (var w : row.data().windows()) {
                    var prior = windows.putIfAbsent(w.slotKey(), w);
                    if (prior != null && !prior.equals(w)) reason = "CONFLICTING_WINDOWS";
                }
            }
            if (current == null && e.cityId() == null && zone == null) reason = "ARCHIVE_TIMEZONE_REQUIRED";
            if (current == null && reason == null) {
                for (var absent : a.missing()) {
                    var prior = sessions.get(absent.sessionId());
                    var data = prior.data();
                    if (Objects.equals(data.cityId(),e.cityId()) && Objects.equals(data.centerId(),e.centerId())
                            && Objects.equals(data.levelId(),e.levelId())) {
                        reason = "POSSIBLE_RESCHEDULE";
                        break;
                    }
                }
            }
            if (current != null && reason == null) reason = merge(b,current,windows);
            if (windows.size() > 100) reason = "TOO_MANY_WINDOWS";
            if (reason != null) {
                for (var row : valid) queue.row(b,row,id,current == null ? null : current.data().version(),reason);
                continue;
            }
            valid.forEach(row -> queue.restored(b,row));
            if (id != null) {
                queue.cancel(Kind.MISSING,b.verificationId(),id);
                if (valid.size() == group.getValue().size()) queue.cancel(Kind.CONFLICT,b.verificationId(),id);
                if (current.data().windows().equals(List.copyOf(windows.values()))
                        && db.linked(id,b.verificationId()) == 1) {
                    db.mark(id,b.verificationId(),0,b.observedAt());
                    if (actor == null) valid.forEach(row -> duplicates.add(row.id()));
                    continue;
                }
            }
            var old = current == null ? null : current.data();
            var input = new Input(b.typeId(),e.levelId(),b.countryId(),e.cityId(),e.centerId(),
                    old == null ? null : old.parentSessionId(), e.examDateStart(),e.examDateEnd(),
                    old == null ? zone : old.timezone(),Status.SCHEDULED,true,List.of(b.url()),
                    List.copyOf(windows.values()),old == null ? null : old.version());
            sessions.publish(id,input,actor,b.verificationId(),b.observedAt());
        }

        if (!duplicates.isEmpty()) db.removed(b.id(),db.discardDuplicates(b.id(),duplicates));

        // A malformed row can be a previously known session. Do not count it as a disappearance.
        if (b.valid() == b.total()) {
            for (var absent : a.missing()) {
                int misses = Math.min(3, absent.misses()+1);
                db.mark(absent.sessionId(),b.verificationId(),misses,null);
                if (misses >= 2) {
                    var key = queue.key(Kind.MISSING,b.verificationId(),absent.sessionId());
                    db.queue(new NewTask(Kind.MISSING,key,queue.digest(misses),b.verificationId(),b.id(),null,
                            absent.sessionId(),absent.version(),misses == 3 ? "SOURCE_HIDDEN" : "MISSING_TWICE"),
                            clock.instant());
                }
            }
        }
    }

    private String merge(Batch b, Detail old, Map<String,Window> incoming) {
        var data = old.data();
        if (!data.published() || data.status() != Status.SCHEDULED) return "STATUS_CONFLICT";
        boolean linked = db.linked(old.id(),b.verificationId()) == 1;
        if ("MANUAL".equals(old.entryType())) {
            if (linked && data.windows().equals(List.copyOf(incoming.values()))) return null;
            return "MANUAL_RECORD";
        }
        if (data.cityId() != null && data.centerId() == null
                && !data.windows().equals(List.copyOf(incoming.values()))) return "AMBIGUOUS_LOCATION";
        if (!linked && data.centerId() == null) return "AMBIGUOUS_LOCATION";
        for (var previous : data.windows()) {
            var next = incoming.putIfAbsent(previous.slotKey(),previous);
            if (next == null || next.equals(previous)) continue;
            if (!linked || data.sourceUrls().size() > 1 || !onlyOpeningDateChanged(previous,next))
                return "REGISTRATION_CONFLICT";
        }
        return null;
    }

    private boolean onlyOpeningDateChanged(Window a, Window b) {
        return b.startDate() != null && b.openingMode() == Opening.FIXED_DATE && a.label().equals(b.label())
                && a.method() == b.method() && Objects.equals(a.address(),b.address())
                && Objects.equals(a.startTime(),b.startTime()) && Objects.equals(a.timezone(),b.timezone())
                && a.inheritable() == b.inheritable();
    }
}
