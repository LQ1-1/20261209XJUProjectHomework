package com.examtracker.audit;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.IntSupplier;

import static java.time.temporal.ChronoUnit.DAYS;

@Service
@RequiredArgsConstructor
public class CleanupService {
    private final RetentionMapper db;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final AuditService audit;

    public void daily() {
        var policy = db.policy();
        var local = clock.instant().atZone(ZoneId.of(policy.scheduleZone()));
        if (local.getHour() == 3 && db.claim(local.toLocalDate(),policy.version()) == 1) run(null);
    }

    public Map<String,Long> run(Long actor) {
        var counts = new LinkedHashMap<String,Long>();
        boolean success = false;
        try {
            var p = db.policy();
            var now = clock.instant();
            // Each chunk commits independently. A failed run reports only committed work.
            while (true) {
                var chunk = transactions.execute(status -> purge(p,now));
                chunk.forEach((key,value) -> counts.merge(key,value,Long::sum));
                if (chunk.get("purgedBatches") < 20) break;
            }
            drain(counts,"batchStats",200,() -> db.removeBatches(now.minus(p.batchDays(),DAYS)));
            drain(counts,"collectionLogs",500,() -> db.retireLogs(now.minus(p.collectionDays(),DAYS)));
            drain(counts,"tasks",500,db::removeTasks);
            drain(counts,"scheduleLogs",500,() -> db.removeSchedules(now.minus(p.scheduleDays(),DAYS)));
            drain(counts,"loginLogs",500,() -> db.removeOperations("LOGIN",now.minus(p.loginDays(),DAYS)));
            drain(counts,"operationLogs",500,() -> db.removeOperations("OPERATION",now.minus(p.operationDays(),DAYS)));
            success = true;
            return counts;
        } finally {
            audit.cleanup(actor,counts,success);
        }
    }

    private Map<String,Long> purge(RetentionPolicy policy, Instant now) {
        var ids = db.expired(policy,now);
        long cancelled = 0, rows = 0;
        for (long id : ids) {
            cancelled += db.cancel(id,now);
            rows += db.removeRows(id);
            if (db.purge(id,now) != 1) throw new IllegalStateException("Batch changed during retention");
        }
        return Map.of("cancelledReviews",cancelled,"stagingRows",rows,"purgedBatches",(long)ids.size());
    }

    private void drain(Map<String,Long> counts, String name, int limit, IntSupplier delete) {
        int changed;
        do {
            changed = transactions.execute(status -> delete.getAsInt());
            counts.merge(name,(long)changed,Long::sum);
        } while (changed == limit);
    }
}
