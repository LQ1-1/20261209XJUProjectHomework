package com.examtracker.collector;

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
import java.util.Objects;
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
            byte[] bytes = cache.take(consumer.permit());
            if (bytes == null || db.claimCached(task.id()) != 1) continue;
            if (valid(consumer, "PARSING")) process(consumer, processor, bytes, null, service.now());
            return true;
        }
        return false;
    }

    private void execute(Reservation r, CollectionProcessor processor) {
        Instant retry = r.nextAllowed();
        Integer code = null;
        boolean success = false;
        try {
            CollectionTransport.Response response = null;
            String error;
            try {
                var authorized = r.consumers().stream().filter(c -> valid(c, "FETCHING")).findFirst();
                if (authorized.isEmpty()) return;
                response = transport.get(r.id(), authorized.get().permit().settings().requestUrl());
                code = response.status();
                if (code == 429 || code == 503) retry = retryAt(response.retryAfter(), service.now(), retry);
                error = switch (code) {
                    case 200 -> null;
                    case 401, 403 -> "ACCESS_DENIED";
                    case 429 -> "RATE_LIMIT";
                    default -> code >= 500 || code == 408 ? "TEMPORARY" : "UNEXPECTED_HTTP";
                };
            } catch (UnknownHostException | ProtocolException unsafe) {
                error = "TARGET_OR_RESPONSE_REJECTED";
            } catch (IOException temporary) {
                error = "TEMPORARY";
            }
            if ("TEMPORARY".equals(error) || "RATE_LIMIT".equals(error)) {
                var tomorrow = service.now().plus(Duration.ofDays(1));
                if (tomorrow.isAfter(retry)) retry = tomorrow;
            }
            // Closing admission commits before taking the final list, including late subscribers.
            db.seal(r.hash(), r.id(), code, retry);
            if (code != null) db.recordHttp(r.id(), code);
            var original = r.consumers().stream().collect(Collectors.toMap(c -> c.task().id(), c -> c));
            for (var task : db.running(r.id())) {
                var consumer = original.computeIfAbsent(task.id(), ignored -> gate.eligible(task));
                if (consumer == null || !valid(consumer, "PARSING")) continue;
                boolean passed = process(consumer, processor, response == null ? null : response.body(), error, retry);
                if (passed && task.purpose() == Purpose.ONLINE_TEST)
                    cache.verified(consumer.permit(), response.body());
                success |= passed;
            }
        } finally {
            gate.received(r, code, retry, success);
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

    private boolean process(Consumer c, CollectionProcessor processor, byte[] body,
                            String error, Instant retry) {
        var task = c.task();
        try {
            Outcome outcome = Outcome.FAILED;
            if (error == null) {
                outcome = processor.process(task.id(), c.permit(), body.clone(),
                        phase -> service.enter(task, phase.name()));
                if (outcome == null || outcome == Outcome.FAILED) error = "STRUCTURE_CHANGED";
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
