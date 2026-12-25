package com.examtracker.collector;

import com.examtracker.admin.AdminMapper;
import com.examtracker.datasource.SourceService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

import static com.examtracker.collector.DispatchMapper.*;
import static com.examtracker.datasource.SourceData.*;
import static java.time.temporal.ChronoUnit.*;
import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
class DispatchService {
    private final DispatchMapper db;
    private final CollectionTransport transport;
    private final SourceService sources;
    private final AdminMapper audit;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    record State(Schedule schedule, Access collection, Access onlineTest, List<Task> recent,
                 CollectionTransport.Mode onlineTestMode, CollectionTransport.Mode collectionMode) {}

    @Transactional(readOnly = true)
    public State state(long id) {
        var plan = sources.get(id);
        return new State(db.schedule(id), access(plan.live(), plan.livePermission()),
                access(plan.draft(), plan.draftPermission()), db.recent(id),
                mode(plan.draft()), mode(plan.live()));
    }

    private CollectionTransport.Mode mode(Snapshot config) {
        return config == null ? null : transport.mode();
    }

    private Access access(Snapshot snapshot, Permission grant) {
        if (snapshot == null) return null;
        var access = db.access(RequestTarget.of(snapshot.settings().requestUrl()).hash());
        if (access == null || grant == null) return access;
        Instant next = access.lastAttemptAt().plus(grant.minimumDays(), DAYS);
        return next.isAfter(access.nextAllowedAt())
                ? new Access(access.lastAttemptAt(), access.lastSuccessAt(), next, access.lastHttpStatus()) : access;
    }

    // These synchronous listeners share the source transaction. A rollback restores the old queue.
    @EventListener
    public void changed(PlanChanged event) {
        var p = event.plan();
        var action = event.action();
        if (!action.equals("SOURCE_ONLINE_TEST")) {
            db.cancel(p.id(), Purpose.ONLINE_TEST, action, now());
        }
        if (!p.enabled() || !p.scope().enabled()) {
            stop(p.id(), action);
        } else if (action.equals("SOURCE_ENABLE") || action.equals("SOURCE_PUBLISH")) {
            var current = db.current(p.id(), Purpose.COLLECTION);
            if (current != null && (!current.hash().equals(p.live().hash())
                    || current.permissionId() != p.live().permissionId())) {
                db.cancel(p.id(), Purpose.COLLECTION, action, now());
                current = null;
            }
            if (current == null) {
                db.start(p.id(), now());
                submit(sources.active(p.id()), 2, now(), null);
            }
        }
    }

    @EventListener
    public void changed(ScopeChanged event) {
        var scope = event.scope();
        for (var p : sources.list(scope.id())) {
            db.cancel(p.id(), Purpose.ONLINE_TEST, "SCOPE_CHANGED", now());
            if (!scope.enabled()) {
                stop(p.id(), "SCOPE_DISABLED");
            } else if (p.enabled() && !event.previouslyEnabled()) {
                db.start(p.id(), now());
            } else if (p.enabled()) {
                db.changeInterval(p.id(), scope.intervalDays());
            }
        }
    }

    private void stop(long id, String reason) {
        db.cancel(id, Purpose.COLLECTION, reason, now());
        db.stop(id, reason);
    }

    @Transactional
    public Task request(long id, long version, Purpose purpose, long actor) {
        var permit = purpose == Purpose.ONLINE_TEST ? sources.onlineTest(id, version) : sources.active(id);
        if (permit.planVersion() != version) throw new ResponseStatusException(CONFLICT);
        if (purpose == Purpose.COLLECTION) {
            var schedule = db.schedule(id);
            if (schedule == null || schedule.pausedReason() != null) throw new ResponseStatusException(CONFLICT);
        }
        audit.log(actor, purpose == Purpose.ONLINE_TEST ? "REQUEST_ONLINE_TEST" : "REQUEST_COLLECTION", id);
        return submit(permit, 1, now(), actor);
    }

    @Transactional
    public void schedule(long id) {
        var permit = sources.active(id);
        var schedule = db.schedule(id);
        if (schedule != null && schedule.nextRunAt() != null && !schedule.nextRunAt().isAfter(now()))
            submit(permit, schedule.priority(), schedule.nextRunAt(), null);
    }

    private Task submit(Permit permit, int priority, Instant at, Long actor) {
        var url = RequestTarget.of(permit.settings().requestUrl());
        var existing = db.current(permit.planId(), permit.purpose());
        db.enqueue(permit, url, priority, at, actor);
        if (existing == null) {
            var request = db.inFlight(url.hash(), permit.minimumDays());
            if (request != null) {
                db.claim(db.current(permit.planId(), permit.purpose()).id(), request);
            } else if (priority == 1) {
                var state = db.access(url.hash());
                if (state != null && (state.nextAllowedAt().isAfter(now())
                        || state.lastAttemptAt().plus(permit.minimumDays(), DAYS).isAfter(now())))
                    throw new ResponseStatusException(TOO_MANY_REQUESTS);
            }
        }
        var task = db.current(permit.planId(), permit.purpose());
        if (priority <= 2 && task.status().equals("PENDING")) events.publishEvent(task);
        return task;
    }

    @Transactional
    public void recover() {
        Instant at = now();
        db.interrupt(at);
        db.skipCycles(at);
        db.closeAdmissions();
        db.resetHosts();
    }

    // Do not compare the live plan's version: editing an unrelated draft also bumps it.
    Permit check(Task task) {
        var p = task.purpose() == Purpose.ONLINE_TEST
                ? sources.onlineTest(task.planId(), task.planVersion()) : sources.active(task.planId());
        if (!Objects.equals(p.hash(), task.hash()) || p.permissionId() != task.permissionId()
                || p.scopeVersion() != task.scopeVersion() && task.purpose() == Purpose.ONLINE_TEST)
            throw new ResponseStatusException(CONFLICT);
        return p;
    }

    @Transactional
    public Permit enter(Task task, String phase) {
        var p = check(task);
        if (db.phase(task.id(), phase) != 1) throw new ResponseStatusException(CONFLICT);
        return p;
    }

    @Transactional
    public void complete(Task task, Permit permit, Outcome outcome, String error, Instant retryAt) {
        var current = check(task);
        var at = now();
        boolean ok = error == null;
        if (db.finish(task.id(), ok ? "SUCCESS" : "FAILED", error, at) != 1) return;
        if (task.purpose() == Purpose.ONLINE_TEST) {
            sources.completeOnlineTest(permit, ok ? Objects.requireNonNull(outcome) : Outcome.FAILED, task.id());
            return;
        }
        int failures = "TEMPORARY".equals(error) ? db.schedule(task.planId()).consecutiveFailures() + 1 : 0;
        boolean pause = !ok && !"RATE_LIMIT".equals(error) && (!"TEMPORARY".equals(error) || failures >= 3);
        Instant next = ok ? at.plus(current.intervalDays(), DAYS) : retryAt;
        db.advance(task.planId(), pause ? null : next, failures, pause ? error : null, ok ? at : null);
        if (ok) events.publishEvent(new CollectionProcessor.BatchReady(task.id()));
        if (pause) audit.log(null, "COLLECTION_PAUSED", task.planId());
    }

    Instant now() { return clock.instant().truncatedTo(MILLIS); }
}
