package com.examtracker.collector;

import com.examtracker.datasource.SourceData.*;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

@Component
@EnableScheduling
@RequiredArgsConstructor
public class SampleCache {
    private static final Duration TTL = Duration.ofMinutes(30);
    private static final int CAPACITY = 16;
    private final Clock clock;
    private final Map<Long,Sample> online = new LinkedHashMap<>();
    private final Map<Long,Sample> manual = new LinkedHashMap<>();

    private record Sample(String hash, long permission, long scopeVersion, Instant expires, List<byte[]> pages) {}

    @Scheduled(fixedDelay = 60000)
    public synchronized void expire() {
        var now = clock.instant();
        online.values().removeIf(sample -> !now.isBefore(sample.expires()));
        manual.values().removeIf(sample -> !now.isBefore(sample.expires()));
    }

    private Instant put(Map<Long,Sample> target, long id, String hash, long permission, long scopeVersion, List<byte[]> pages) {
        expire();
        target.remove(id);
        if (target.size() >= CAPACITY) target.remove(target.keySet().iterator().next());
        Instant until = clock.instant().plus(TTL);
        target.put(id, new Sample(hash, permission, scopeVersion, until, copy(pages)));
        return until;
    }

    public synchronized Instant manual(long id, String hash, List<byte[]> pages) {
        return put(manual, id, hash, 0, 0, pages);
    }

    public synchronized List<byte[]> manual(long id, String hash) {
        expire();
        var sample = manual.get(id);
        return sample != null && sample.hash().equals(hash) ? copy(sample.pages()) : null;
    }

    synchronized void verified(Permit permit, List<byte[]> pages) {
        if (permit.purpose() != Purpose.ONLINE_TEST) throw new IllegalArgumentException();
        put(online, permit.planId(), permit.hash(), permit.permissionId(), permit.scopeVersion(), pages);
    }

    synchronized List<Long> available() {
        expire();
        return List.copyOf(online.keySet());
    }

    private Sample matching(Permit permit) {
        expire();
        var sample = online.get(permit.planId());
        if (sample == null || !sample.hash().equals(permit.hash()) || sample.scopeVersion() != permit.scopeVersion()
                || sample.permission() != permit.permissionId()) return null;
        return sample;
    }

    private static List<byte[]> copy(List<byte[]> pages) {
        return pages.stream().map(byte[]::clone).toList();
    }

    public synchronized List<byte[]> preview(Permit permit) {
        var sample = matching(permit);
        return permit.purpose() == Purpose.ONLINE_TEST && sample != null ? copy(sample.pages()) : null;
    }

    synchronized List<byte[]> take(Permit permit) {
        if (permit.purpose() != Purpose.COLLECTION || matching(permit) == null) return null;
        return online.remove(permit.planId()).pages();
    }

    public synchronized void clear(long id) {
        manual.remove(id);
        online.remove(id);
    }

    @TransactionalEventListener
    public synchronized void changed(PlanChanged event) {
        switch (event.action()) {
            case "SOURCE_REVOKE", "SOURCE_REVIEW", "SOURCE_DISABLE", "SOURCE_DISCARD" -> clear(event.plan().id());
            default -> { }
        }
    }
}
