package com.examtracker.audit;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

@Service
@RequiredArgsConstructor
public class AuditService {
    public enum Category { LOGIN, OPERATION, COLLECTION, SCHEDULE }
    public record Query(Category category, String action, String status, Long actorId, Long targetId,
                        Instant from, Instant until, Integer page, Integer size) {
        public Query {
            page = page == null ? 1 : page;
            size = size == null ? 20 : size;
            if (page < 1 || size < 1 || size > 100 || (from != null && until != null && !from.isBefore(until))
                    || (actorId != null && actorId < 1) || (targetId != null && targetId < 1)
                    || (action != null && !action.matches("[A-Z0-9_]{1,64}"))
                    || (status != null && !status.matches("[A-Z_]{1,32}")))
                throw new ResponseStatusException(BAD_REQUEST);
        }
    }
    public record Event(long id, Category category, String action, String status, Long actorId, Long targetId,
                        Long requestId, Integer httpStatus, String phase, String reason, Long affected,
                        String details, Instant createdAt) {}
    public record Page(long total, int page, int size, List<Event> items) {}

    private final AuditMapper db;
    private final Clock clock;
    private final ObjectMapper json;

    public void login(Long actor) {
        db.authentication("LOGIN", actor == null ? "FAILED" : "SUCCESS", actor, clock.instant());
    }

    public void logout(long actor) {
        db.authentication("LOGOUT", "SUCCESS", actor, clock.instant());
    }

    public void scheduled(String job, IntSupplier work) {
        int count;
        try {
            count = work.getAsInt();
        } catch (RuntimeException failure) {
            db.job(job, "FAILED", null, 0, null, clock.instant());
            throw failure;
        }
        db.job(job, "SUCCESS", null, count, null, clock.instant());
    }

    void cleanup(Long actor, Map<String,Long> counts, boolean success) {
        long affected = counts.values().stream().mapToLong(Long::longValue).sum();
        db.job("RETENTION_CLEANUP", success ? "SUCCESS" : "FAILED", actor, affected,
                json.writeValueAsString(counts), clock.instant());
    }

    @Transactional(readOnly=true)
    public Page search(Query q) {
        return new Page(db.count(q), q.page(), q.size(), db.events(q, (q.page()-1L)*q.size()));
    }
}
