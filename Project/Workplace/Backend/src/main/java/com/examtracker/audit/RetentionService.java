package com.examtracker.audit;

import com.examtracker.admin.AdminMapper;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.ZoneId;

import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
public class RetentionService {
    public record SourceLimit(long planId, Integer days, long version) {}
    public record Change(@Min(1) @Max(36500) Integer days, @NotNull @PositiveOrZero Long version) {}

    private final RetentionMapper db;
    private final AdminMapper audit;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public RetentionPolicy policy() { return db.policy(); }

    @Transactional
    public RetentionPolicy configure(RetentionPolicy p, long actor) {
        var zones = ZoneId.getAvailableZoneIds();
        if (!zones.contains(p.scheduleZone()) || !zones.contains(p.displayZone())
                || p.batchDays() < Math.max(p.publishedDays(), p.rejectedDays()))
            throw new ResponseStatusException(BAD_REQUEST);
        var now = clock.instant();
        if (db.configure(p, actor, now) != 1) throw new ResponseStatusException(CONFLICT);
        db.setting("admin.display_timezone", p.displayZone(), now);
        db.setting("review.manual_interval_days", Integer.toString(p.manualIntervalDays()), now);
        audit.log(actor, "RETENTION_CHANGE", 1L);
        events.publishEvent(p);
        return db.policy();
    }

    public SourceLimit source(long id) {
        var limit = db.source(id);
        if (limit == null) throw new ResponseStatusException(NOT_FOUND);
        return limit;
    }

    @Transactional
    public SourceLimit change(long id, Change input, long actor) {
        if (db.sourceLimit(id, input.days(), input.version(), actor, clock.instant()) != 1)
            throw new ResponseStatusException(CONFLICT);
        audit.log(actor, "SOURCE_RETENTION_CHANGE", id);
        return source(id);
    }
}
