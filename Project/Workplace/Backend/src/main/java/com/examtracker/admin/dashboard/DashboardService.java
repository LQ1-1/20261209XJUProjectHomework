package com.examtracker.admin.dashboard;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

@Service
@Transactional(readOnly=true)
@RequiredArgsConstructor
public class DashboardService {
    public enum Metric { COUNTRIES, BRANDS, SOURCES, EXAMS, PLANS }
    public enum PlanState { UNAUTHORIZED, PAUSED, PENDING, RUNNING, RETRYING, READY }
    public record Group(String key, long count) {}
    public record Run(long id, long planId, String status, String reason, Integer httpStatus, Instant createdAt) {}
    public record Item(long id, String label, String state, Instant nextRunAt) {}
    public record Page(long total, int page, int size, List<Item> items) {}
    public record Summary(Instant asOf, String displayZone, long countries, long brands, long sources, long exams,
                          List<Group> plans, List<Group> pending, List<Run> recent, List<Run> exceptions) {}

    private final DashboardMapper db;
    private final Clock clock;

    public Summary summary() {
        var now = clock.instant();
        return new Summary(now,db.displayZone(),db.count(Metric.COUNTRIES,null,now),db.count(Metric.BRANDS,null,now),
                db.count(Metric.SOURCES,null,now),db.count(Metric.EXAMS,null,now),
                db.plans(now),db.pending(),db.recent(false),db.recent(true));
    }

    public Page page(Metric metric, PlanState state, int page, int size) {
        if (page<1 || size<1 || size>100 || (state!=null && metric!=Metric.PLANS))
            throw new ResponseStatusException(BAD_REQUEST);
        var now = clock.instant();
        return new Page(db.count(metric,state,now),page,size,db.page(metric,state,now,size,(page-1L)*size));
    }
}
