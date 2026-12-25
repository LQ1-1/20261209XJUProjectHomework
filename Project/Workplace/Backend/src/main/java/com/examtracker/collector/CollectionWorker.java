package com.examtracker.collector;

import com.examtracker.datasource.PagePolicy;
import com.examtracker.parser.ScheduleParser;
import com.examtracker.datasource.SourceData.Outcome;
import com.examtracker.datasource.SourceData.Purpose;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.ProtocolException;
import java.net.UnknownHostException;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

import static com.examtracker.collector.RequestGate.*;

@Component
@Slf4j
@RequiredArgsConstructor
class CollectionWorker {
    private final DispatchMapper db;
    private final DispatchService service;
    private final RequestGate gate;
    private final CollectionTransport transport;
    private final SampleCache cache;

    @Transactional(propagation = Propagation.NEVER)
    public boolean runOne(CollectionProcessor processor) {
        var first = db.candidate(service.now());
        if ((first == null || first.priority() > 1) && processCached(processor)) return true;
        if (first == null) return false;
        var participants = db.pending(first.urlHash(), service.now()).stream()
                .map(gate::eligible).filter(Objects::nonNull).toList();
        if (participants.isEmpty()) return true;
        Reservation reservation;
        try {
            reservation = gate.reserve(participants);
        } catch (Busy lostRace) {
            // Another worker may have won this host while other hosts are still ready.
            var next = db.candidate(service.now());
            return next != null && next.id() != first.id();
        }
        execute(reservation, processor);
        return true;
    }

    private boolean processCached(CollectionProcessor processor) {
        var plans = cache.available();
        if (plans.isEmpty()) return false;
        for (var task : db.firstRuns(plans)) {
            var consumer = gate.eligible(task);
            if (consumer == null) continue;
            var bytes = cache.take(consumer.permit());
            if (bytes == null || db.claimCached(task.id()) != 1) continue;
            if (valid(consumer, "PARSING")) process(consumer, processor, bytes, null, service.now());
            return true;
        }
        return false;
    }

    private record Fetch(Integer code, byte[] body, String error, Instant retry) {}

    private Fetch fetch(long request, String url, Instant retry) {
        try {
            var response = transport.get(request,url);
            int code = response.status();
            if (code == 429 || code == 503) retry = retryAt(response.retryAfter(), service.now(), retry);
            String error = switch (code) {
                case 200 -> null;
                case 401, 403 -> "ACCESS_DENIED";
                case 429 -> "RATE_LIMIT";
                default -> code >= 500 || code == 408 ? "TEMPORARY" : "UNEXPECTED_HTTP";
            };
            if ("TEMPORARY".equals(error) || "RATE_LIMIT".equals(error))
                retry = later(retry,service.now().plus(Duration.ofDays(1)));
            return new Fetch(code,response.body(),error,retry);
        } catch (ChromeDocument.Unavailable missing) {
            return new Fetch(null,null,"BROWSER_UNAVAILABLE",retry);
        } catch (UnknownHostException | ProtocolException unsafe) {
            return new Fetch(null,null,"TARGET_OR_RESPONSE_REJECTED",retry);
        } catch (IOException temporary) {
            return new Fetch(null,null,"TEMPORARY",later(retry,service.now().plus(Duration.ofDays(1))));
        }
    }

    private static Instant later(Instant a, Instant b) { return a.isAfter(b) ? a : b; }

    private void execute(Reservation r, CollectionProcessor processor) {
        var retry = r.nextAllowed();
        Integer code = null;
        int completedPages = 0;
        var extra = new LinkedHashMap<String,Fetch>();
        try {
            var authorized = r.consumers().stream().filter(c -> valid(c, "FETCHING")).findFirst();
            if (authorized.isEmpty()) return;
            var response = fetch(r.id(),authorized.get().permit().settings().requestUrl(),retry);
            code = response.code();
            retry = response.retry();
            db.seal(r.hash(),r.id(),code,retry);
            var original = r.consumers().stream().collect(Collectors.toMap(c -> c.task().id(), c -> c));
            var active = new ArrayList<Consumer>();
            for (var task : db.running(r.id())) {
                var c = original.computeIfAbsent(task.id(), ignored -> gate.eligible(task));
                if (c != null) active.add(c);
            }
            var pages = new ArrayList<byte[]>();
            var counts = new HashMap<Long,Integer>();
            int bytes = 0;
            while (!active.isEmpty()) {
                if (response.code() != null) db.recordHttp(r.id(),response.code());
                String error = response.error();
                if (error == null) {
                    bytes += response.body().length;
                    if (bytes > 2 * 1024 * 1024) error = "PAGE_LIMIT";
                    else pages.add(response.body());
                }
                int index = pages.size();
                for (var it = active.iterator(); it.hasNext();) {
                    var c = it.next();
                    if (error == null) {
                        if (!valid(c, "PARSING")) { it.remove(); continue; }
                        int count = ScheduleParser.pageCount(c.permit().settings(),response.body(),index);
                        if (index == 1) counts.put(c.task().id(), count);
                        if (count == counts.get(c.task().id()) && count > index) continue;
                    }
                    if (process(c,processor,pages,error,retry)) {
                        completedPages = index;
                        if (c.task().purpose() == Purpose.ONLINE_TEST) cache.verified(c.permit(),pages);
                    }
                    it.remove();
                }
                if (active.isEmpty()) break;
                // Remaining consumers share the same normalized URL and final page parameter.
                String host = active.getFirst().task().host();
                var due = db.nextPageAt(host,r.id());
                if (due == null) break;
                var wait = Duration.between(service.now(),due);
                if (wait.isPositive()) Thread.sleep(wait);
                active.removeIf(c -> !valid(c,"FETCHING"));
                if (active.isEmpty()) break;
                var settings = active.getFirst().permit().settings();
                var url = PagePolicy.from(settings).url(settings.requestUrl(),index+1);
                var target = RequestTarget.of(url);
                int days = active.stream().mapToInt(c -> c.permit().minimumDays()).max().orElseThrow();
                try {
                    var limit = gate.reservePage(r,target,days);
                    active.removeIf(c -> !valid(c,"FETCHING"));
                    if (active.isEmpty()) break;
                    response = fetch(r.id(),url,limit);
                    extra.put(target.hash(),response);
                    db.seal(target.hash(),r.id(),response.code(),response.retry());
                } catch (Busy cooling) {
                    var state = db.access(target.hash());
                    var allowed = state == null ? retry : later(state.nextAllowedAt(),
                            state.lastAttemptAt().plus(Duration.ofDays(days)));
                    response = new Fetch(null,null,"RATE_LIMIT",allowed);
                }
                retry = later(retry,response.retry());
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            gate.received(r,code,retry,completedPages > 0);
            int index = 1;
            for (var page : extra.entrySet()) {
                var f = page.getValue();
                db.response(page.getKey(),r.id(),f.code(),++index <= completedPages ? service.now() : null,f.retry());
            }
            for (var task : db.running(r.id())) {
                db.finish(task.id(), "INTERRUPTED", "WORKER_INTERRUPTED", service.now());
            }
        }
    }

    private boolean valid(Consumer c, String phase) {
        try {
            service.enter(c.task(), phase);
            return true;
        } catch (ResponseStatusException invalid) {
            db.finish(c.task().id(), "CANCELLED", "PERMIT_CHANGED", service.now());
            return false;
        }
    }

    private boolean process(Consumer c, CollectionProcessor processor, List<byte[]> body,
                            String error, Instant retry) {
        var task = c.task();
        try {
            Outcome outcome = Outcome.FAILED;
            if (error == null) {
                var result = processor.processWithDetails(task.id(), c.permit(), body.stream().map(byte[]::clone).toList(),
                        phase -> service.enter(task, phase.name()));
                outcome = result.outcome();
                if (outcome == null || outcome == Outcome.FAILED)
                    error = result.failure() == null ? "STRUCTURE_CHANGED" : result.failure().name();
            }
            service.complete(task, c.permit(), outcome, error, retry);
            return error == null;
        } catch (ResponseStatusException invalid) {
            db.finish(task.id(), "CANCELLED", "PERMIT_CHANGED", service.now());
        } catch (RuntimeException failed) {
            // One parser must not prevent other authorized consumers from finishing.
            log.warn("Local processing interrupted for collection task {}", task.id());
            db.finish(task.id(), "INTERRUPTED", "PROCESSING_ERROR", service.now());
        }
        return false;
    }

    static Instant retryAt(String value, Instant now, Instant minimum) {
        if (value == null) return minimum;
        Instant requested;
        var maximum = Instant.parse("9999-12-31T23:59:59Z");
        if (value.matches("[0-9]+")) {
            try {
                requested = now.plusSeconds(Long.parseLong(value));
            } catch (DateTimeException | ArithmeticException | NumberFormatException overflow) {
                return maximum;
            }
        } else {
            try {
                requested = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            } catch (DateTimeException invalid) {
                return minimum;
            }
        }
        if (requested.isAfter(maximum)) return maximum;
        return requested.isAfter(minimum) ? requested : minimum;
    }
}
