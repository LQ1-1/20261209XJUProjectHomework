package com.examtracker.collector;

import com.examtracker.admin.dashboard.DashboardService;
import com.examtracker.audit.*;
import com.examtracker.datasource.SourceData.Purpose;
import com.examtracker.review.ReviewService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.temporal.ChronoUnit;

import static com.examtracker.admin.dashboard.DashboardService.*;
import static com.examtracker.audit.AuditService.*;
import static com.examtracker.review.ReviewData.*;
import static java.time.temporal.ChronoUnit.DAYS;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="EXAMTRACKER_TEST_DB", matches="true")
class OperationsTest extends DispatchFixture {
    @Autowired DashboardService dashboard;
    @Autowired ReviewService reviews;
    @Autowired AuditService audit;
    @Autowired RetentionService settings;
    @Autowired CleanupService cleanup;
    @Autowired TransactionTemplate transactions;

    static final String ONE = """
        {"count":1,"data":[{"country":"DE","name":"IELTS Academic","date":"2028-05-04","national":true}]}
        """;

    private Task first() {
        respond(ONE);
        assertThat(worker.runOne(processor)).isTrue();
        return reviews.list(State.PENDING,Kind.FIRST_BATCH,1,10).getFirst();
    }

    private void decide(Task task, Action action) {
        reviews.decide(task.id(),new Decision(task.version(),task.businessVersion(),action,
                "Europe/Berlin",null,null),actor);
    }

    // The fixture needs committed workers. Roll back global cleanup and settings after each assertion.
    private void isolated(Runnable body) {
        transactions.executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            body.run();
        });
    }

    @Test
    void dashboardAndLogsFollowCollectionAndPublication() {
        var plan = liveJson();
        var queued = service.request(plan.id(),plan.version(),Purpose.COLLECTION,actor);
        var before = dashboard.summary();
        assertThat(before.countries()).isOne();
        assertThat(before.brands()).isOne();
        assertThat(before.sources()).isOne();
        assertThat(before.exams()).isZero();
        assertThat(before.plans()).containsExactly(new Group("PENDING",1));
        assertThat(dashboard.page(Metric.PLANS,PlanState.PENDING,1,10).items().getFirst().id()).isEqualTo(plan.id());
        for (var m : new Metric[]{Metric.COUNTRIES, Metric.BRANDS, Metric.SOURCES}) {
            var page = dashboard.page(m,null,1,10);
            assertThat(page.total()).isOne();
            assertThat(page.items().getFirst().label()).isNotBlank();
        }
        var task = first();
        var pending = dashboard.summary();
        assertThat(pending.pending()).contains(new Group("FIRST_BATCH",1));
        assertThat(pending.recent().getFirst().id()).isEqualTo(queued.id());
        assertThat(pending.exceptions()).isEmpty();
        var result = audit.search(new Query(Category.COLLECTION,"COLLECTION","SUCCESS",actor,plan.id(),
                START,START.plusSeconds(1),1,10));
        assertThat(result.total()).isOne();
        assertThat(result.items().getFirst().httpStatus()).isEqualTo(200);
        assertThat(result.items().getFirst().id()).isEqualTo(queued.id());
        assertThat(result.toString()).doesNotContain(host,"IELTS");
        decide(task,Action.APPROVE);
        assertThat(dashboard.summary().exams()).isOne();
        assertThat(dashboard.page(Metric.EXAMS,null,1,10).items()).hasSize(1);
        clock.time = START.plus(7,DAYS);
        service.schedule(plan.id());
        http.response = new CollectionTransport.Response(503,null,new byte[0]);
        worker.runOne(processor);
        assertThat(dashboard.summary().exceptions().getFirst().httpStatus()).isEqualTo(503);
        assertThat(dashboard.page(Metric.PLANS,PlanState.RETRYING,1,10).total()).isOne();
    }

    @Test
    void pendingProtectedUntilSourceDeadlineThenOnlyConclusionRemains() {
        var plan = liveJson();
        var task = first();
        isolated(() -> {
            clock.time = START.plus(40,DAYS);
            cleanup.run(actor);
            assertThat(reviews.preview(task.id()).rows()).hasSize(1);
            var limit = settings.source(plan.id());
            settings.change(plan.id(),new RetentionService.Change(3,limit.version()),actor);
            assertThat(cleanup.run(actor)).containsEntry("cancelledReviews",1L).containsEntry("stagingRows",1L);
            var expired = reviews.preview(task.id());
            assertThat(expired.detailsExpired()).isTrue();
            assertThat(expired.task().result()).isEqualTo("STORAGE_EXPIRED");
            assertThat(expired.task().status()).isEqualTo(State.CANCELLED);
            assertThat(expired.rows()).isEmpty();
            assertThat(dashboard.summary().exams()).isZero();
        });
    }

    @Test
    void duplicateRemovedImmediatelyAndPublishedHistoryOutlivesBatchAndLog() {
        var plan = liveJson();
        var task = first();
        decide(task,Action.APPROVE);
        clock.time = START.plus(7,DAYS);
        service.schedule(plan.id());
        worker.runOne(processor);
        assertThat(sql.queryForObject("SELECT SUM(removed_rows) FROM collection_batch",Integer.class)).isOne();
        processor.recover();
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM reviewable_batch",Integer.class)).isEqualTo(2);
        isolated(() -> {
            assertThat(cleanup.run(actor)).containsEntry("stagingRows",1L);
            assertThat(reviews.preview(task.id()).detailsExpired()).isTrue();
            clock.time = START.plus(190,DAYS);
            var counts = cleanup.run(actor);
            assertThat(counts).containsEntry("batchStats",2L).containsEntry("collectionLogs",2L);
            assertThat(dashboard.summary().recent()).isEmpty();
            assertThat(dashboard.summary().exams()).isOne();
            assertThat(reviews.preview(task.id()).task().result()).isEqualTo("APPROVE");
            assertThat(sql.queryForObject("SELECT COUNT(*) FROM exam_change_history",Integer.class)).isOne();
            assertThat(sql.queryForObject("SELECT COUNT(*) FROM source_permission WHERE plan_id=?",Integer.class,plan.id())).isOne();
            var log = audit.search(new Query(Category.SCHEDULE,"RETENTION_CLEANUP","SUCCESS",actor,null,
                    clock.time,null,1,1));
            assertThat(log.items().getFirst().details()).contains("stagingRows","collectionLogs");
        });
    }

    @Test
    void rejectedAndInterruptedBatchesRespectDifferentDeadlines() {
        liveJson();
        var task = first();
        decide(task,Action.REJECT);
        isolated(() -> {
            clock.time = START.plus(29,DAYS);
            assertThat(cleanup.run(actor)).containsEntry("stagingRows",0L);
            sql.update("UPDATE collection_task SET status='INTERRUPTED' WHERE host=?",host);
            clock.time = START.plus(31,DAYS);
            assertThat(cleanup.run(actor)).containsEntry("stagingRows",0L);
            sql.update("UPDATE collection_task SET status='SUCCESS' WHERE host=?",host);
            assertThat(cleanup.run(actor)).containsEntry("stagingRows",1L);
            assertThat(reviews.preview(task.id()).task().result()).isEqualTo("REJECT");
        });
    }

    @Test
    void cleanupClaimsConfiguredLocalDateOnceAndExpiresLogsByCategory() {
        isolated(() -> {
            var key = "TEST_RETENTION";
            for (var category : new String[]{"LOGIN","OPERATION"}) {
                sql.update("INSERT INTO operation_log(category,action,created_at) VALUES(?,?,?)",
                        category,key,START.minus(200,DAYS));
            }
            clock.time = START.plus(19,ChronoUnit.HOURS);
            cleanup.daily();
            cleanup.daily();
            var log = audit.search(new Query(Category.SCHEDULE,"RETENTION_CLEANUP",null,null,null,
                    clock.time,clock.time.plusSeconds(1),1,20));
            assertThat(log.total()).isOne();
            var remaining = audit.search(new Query(null,key,null,null,null,null,null,1,20));
            assertThat(remaining.items()).extracting(Event::category).containsExactly(Category.OPERATION);
        });
    }

    @Test
    void expiredLogsAreHiddenEvenWhenTheirTasksMustRemainForReview() {
        var plan = liveJson();
        var task = first();
        isolated(() -> {
            clock.time = START.plus(181,DAYS);
            assertThat(cleanup.run(actor)).containsEntry("collectionLogs",1L).containsEntry("tasks",0L);
            assertThat(service.state(plan.id()).recent()).isEmpty();
            assertThat(dashboard.summary().recent()).isEmpty();
            assertThat(reviews.preview(task.id()).rows()).hasSize(1);
            decide(task,Action.APPROVE);
            assertThat(cleanup.run(actor)).containsEntry("stagingRows",0L);
            clock.time = clock.time.plus(7,DAYS);
            assertThat(cleanup.run(actor)).containsEntry("stagingRows",1L).containsEntry("tasks",1L);
        });
    }

    @Test
    void singleRunDrainsSeveralChunksAndFailedJobsRecordNoExceptionPayload() {
        isolated(() -> {
            sql.update("""
                INSERT INTO scheduled_task_log(action,status,affected,created_at)
                WITH RECURSIVE n AS (SELECT 1 AS k UNION ALL SELECT k+1 FROM n WHERE k<503)
                SELECT 'TEST_JOB','SUCCESS',0,? FROM n
                """,START.minus(91,DAYS));
            assertThat(cleanup.run(actor)).containsEntry("scheduleLogs",503L);
            assertThatThrownBy(() -> audit.scheduled("TEST_JOB",() -> {
                throw new IllegalStateException("private-payload");
            })).isInstanceOf(IllegalStateException.class);
            var log = audit.search(new Query(Category.SCHEDULE,"TEST_JOB",null,null,null,null,null,1,10));
            assertThat(log.total()).isOne();
            assertThat(log.items().getFirst().status()).isEqualTo("FAILED");
            assertThat(log.toString()).doesNotContain("private-payload");
        });
    }
}
