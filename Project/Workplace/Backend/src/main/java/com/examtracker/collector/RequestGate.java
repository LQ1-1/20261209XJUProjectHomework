package com.examtracker.collector;

import com.examtracker.datasource.SourceData.Permit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

import static com.examtracker.collector.DispatchMapper.Task;
import static java.time.temporal.ChronoUnit.DAYS;

@Service
@RequiredArgsConstructor
class RequestGate {
    private final DispatchMapper db;
    private final DispatchService service;

    record Consumer(Task task, Permit permit) {}
    record Reservation(long id, String hash, List<Consumer> consumers, Instant nextAllowed) {}

    static class Busy extends RuntimeException {}

    // Nothing outside MySQL is touched in this transaction. Losing any guard rolls back all claims.
    @Transactional
    public Reservation reserve(List<Consumer> consumers) {
        var leader = consumers.getFirst().task();
        long id = leader.id();
        Instant now = service.now();
        int days = consumers.stream().mapToInt(c -> c.permit().minimumDays()).max().orElseThrow();
        Instant next = now.plus(days, DAYS);
        for (var c : consumers) {
            if (!leader.urlHash().equals(c.task().urlHash()) || db.claim(c.task().id(), id) != 1) throw new Busy();
        }
        db.ensureHost(leader.host(), now);
        int seconds = Math.max(10, db.setting("domain_interval_seconds"));
        if (db.acquireHost(leader.host(), id, now, now.plusSeconds(seconds)) != 1) throw new Busy();
        db.ensureUrl(leader.urlHash(), now, next, id);
        if (db.reserve(leader.urlHash(), now, next, id, days) != 1) throw new Busy();
        return new Reservation(id, leader.urlHash(), consumers, next);
    }

    // The original host lease stays held. Never attach a new consumer midway through a document.
    @Transactional
    public Instant reservePage(Reservation root, RequestTarget target, int days) {
        var now = service.now();
        var next = now.plus(days, DAYS);
        int seconds = Math.max(10, db.setting("domain_interval_seconds"));
        if (!root.consumers().getFirst().task().host().equals(target.host())
                || db.advanceHost(target.host(),root.id(),now,now.plusSeconds(seconds)) != 1) throw new Busy();
        db.ensureUrl(target.hash(),now,next,root.id());
        if (db.reserve(target.hash(),now,next,root.id(),days) != 1) throw new Busy();
        db.seal(target.hash(),root.id(),null,next);
        return next;
    }

    @Transactional
    public void received(Reservation r, Integer code, Instant retryAt, boolean success) {
        db.response(r.hash(), r.id(), code, success ? service.now() : null, retryAt);
        db.releaseHost(r.id());
    }

    Consumer eligible(Task task) {
        try {
            return new Consumer(task, service.check(task));
        } catch (ResponseStatusException invalid) {
            db.finish(task.id(), "CANCELLED", "PERMIT_CHANGED", service.now());
            return null;
        }
    }
}
