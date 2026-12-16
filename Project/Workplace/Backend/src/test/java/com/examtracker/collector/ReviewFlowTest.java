package com.examtracker.collector;

import com.examtracker.review.MissingPolicy;
import com.examtracker.review.ReviewService;
import com.examtracker.security.AdminPrincipal;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import com.examtracker.exam.session.SessionService;
import com.examtracker.exam.session.SessionData;
import com.examtracker.datasource.SourceData;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import java.time.LocalDate;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.concurrent.*;

import static com.examtracker.review.ReviewData.*;
import static java.time.temporal.ChronoUnit.DAYS;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "EXAMTRACKER_TEST_DB", matches = "true")
class ReviewFlowTest extends DispatchFixture {
    @Autowired ReviewService reviews;
    @Autowired MissingPolicy policies;
    @Autowired SessionService sessions;
    @Autowired WebApplicationContext context;

    private void collect(String body) {
        respond(body);
        db.due(clock.time).forEach(service::schedule);
        assertThat(worker.runOne(processor)).isTrue();
        clock.time = clock.time.plus(7,DAYS);
    }

    private String page(int first, int last) {
        var rows = new StringJoiner(",");
        for (int i=first; i<=last; i++)
            rows.add("""
                    {"country":"DE","name":"IELTS Academic","date":"2028-05-%02d","national":true}
                    """.formatted(i));
        return "{\"count\":" + (last-first+1) + ",\"data\":[" + rows + "]}";
    }

    private List<Task> pending(Kind kind) {
        return reviews.list(State.PENDING,kind,1,100).stream()
                .filter(t -> t.batchId()!=null && sql.queryForObject(
                        "SELECT COUNT(*) FROM collection_batch b JOIN source_plan p ON p.id=b.plan_id WHERE b.id=? AND p.scope_id=?",
                        Integer.class,t.batchId(),scope.id())==1).toList();
    }

    private Task only(Kind kind) {
        var found = pending(kind);
        assertThat(found).hasSize(1);
        return found.getFirst();
    }

    private Task decide(Task t, Action action) {
        return reviews.decide(t.id(),new Decision(t.version(),t.businessVersion(),action,"Europe/Berlin",null,null),actor);
    }

    private int visible() {
        return sql.queryForObject("SELECT COUNT(*) FROM visible_exam",Integer.class);
    }

    private void conflict(Runnable attempt) {
        assertThatThrownBy(attempt::run).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode().value()).isEqualTo(409));
    }

    @Test
    void evidenceFollowsLiveVerificationAndPublicVisibilityWithoutIssuingRequests() throws Exception {
        var draft = jsonDraft();
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var admin = user(new AdminPrincipal(admins.superAdmin()));
        String path = "/api/v1/admin/sources/" + draft.id() + "/evidence?version=";
        mvc.perform(get(path + draft.version())).andExpect(status().isUnauthorized());
        mvc.perform(get(path + draft.version()).with(admin)).andExpect(status().isConflict());
        respond(page(1,6));
        var online = service.request(draft.id(),draft.version(),SourceData.Purpose.ONLINE_TEST,actor);
        assertThat(worker.runOne(processor)).isTrue();
        var live = enable(draft);
        assertThat(worker.runOne(processor)).isTrue();
        var first = only(Kind.FIRST_BATCH);
        mvc.perform(get(path + draft.version()).with(admin)).andExpect(status().isConflict());
        mvc.perform(get(path + live.version()).with(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.access.taskId").value(online.id()))
                .andExpect(jsonPath("$.access.httpStatus").value(200))
                .andExpect(jsonPath("$.firstReview.taskId").value(first.id()))
                .andExpect(jsonPath("$.firstReview.validRows").value(6))
                .andExpect(jsonPath("$.examples").isEmpty());
        decide(first,Action.APPROVE);
        var report = sources.evidence(live.id(),live.version());
        assertThat(report.verification()).isEqualTo(SourceData.Verification.APPROVED);
        assertThat(report.firstReview().result()).isEqualTo("APPROVE");
        assertThat(report.examples()).hasSize(5);
        assertThat(report.examples().getFirst().total()).isEqualTo(6);
        mvc.perform(get("/api/v1/public/exams")).andExpect(jsonPath("$.total").value(6))
                .andExpect(jsonPath("$.items[0].exam.id").value(report.examples().getFirst().sessionId()));
        var edited = sources.edit(live.id(),new SourceData.Edit(live.version(),draft(url + "&other")),actor);
        assertThat(sources.evidence(live.id(),edited.version()).configHash()).isEqualTo(live.live().hash());
        sql.update("UPDATE collection_task SET log_retired=TRUE WHERE id=?",online.id());
        assertThat(sources.evidence(live.id(),edited.version()).access()).isNull();
        var revoked = sources.revoke(live.id(),edited.version(),actor);
        assertThat(sources.evidence(live.id(),revoked.version()).examples()).isEmpty();
        mvc.perform(get("/api/v1/public/exams")).andExpect(jsonPath("$.total").value(0));
        assertThat(http.calls).hasValue(1);
    }

    @Test
    void latestCompleteBatchSupersedesThePreviewAndSeparatesInvalidRows() {
        liveJson();
        collect(JSON);
        var first = only(Kind.FIRST_BATCH);
        assertThat(reviews.preview(first.id()).rows()).hasSize(2);
        assertThat(visible()).isZero();
        collect(JSON);
        assertThat(only(Kind.FIRST_BATCH).version()).isEqualTo(first.version());
        collect(JSON.replace("2028-05-04","2028-05-05"));
        var latest = only(Kind.FIRST_BATCH);
        assertThat(latest.id()).isEqualTo(first.id());
        assertThat(latest.version()).isGreaterThan(first.version());
        conflict(() -> decide(first,Action.APPROVE));
        assertThat(visible()).isZero();
        decide(latest,Action.APPROVE);
        assertThat(visible()).isOne();
        assertThat(sql.queryForObject("SELECT entry_type FROM exam_session",String.class)).isEqualTo("AUTOMATIC");
        assertThat(sql.queryForObject("SELECT COUNT(verification_id) FROM exam_session_source",Integer.class)).isOne();
        var issue = only(Kind.ANOMALY);
        assertThat(reviews.preview(issue.id()).rows().getFirst().data().issues()).contains("UNKNOWN_CITY");
        decide(issue,Action.REJECT);
        collect(JSON.replace("2028-05-04","2028-05-05"));
        assertThat(pending(Kind.ANOMALY)).isEmpty();
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM exam_change_history",Integer.class)).isOne();
        conflict(() -> decide(latest,Action.APPROVE));
    }

    @Test
    void revokedOrIncompleteBatchesNeverPublish() {
        var p = liveJson();
        collect(page(1,2));
        var first = only(Kind.FIRST_BATCH);
        collect(page(1,2).replace("\"count\":2","\"count\":3"));
        assertThat(only(Kind.FIRST_BATCH)).isEqualTo(first);
        sources.revoke(p.id(),p.version(),actor);
        conflict(() -> decide(first,Action.APPROVE));
        assertThat(visible()).isZero();
    }

    @Test
    void competingApprovalsOnlyPublishOnce() throws Exception {
        liveJson();
        collect(page(1,2));
        var task = only(Kind.FIRST_BATCH);
        var start = new CyclicBarrier(2);
        Callable<Integer> approve = () -> {
            start.await(5,TimeUnit.SECONDS);
            try {
                decide(task,Action.APPROVE);
                return 200;
            } catch (ResponseStatusException e) { return e.getStatusCode().value(); }
        };
        try (var threads = Executors.newFixedThreadPool(2)) {
            var a = threads.submit(approve);
            var b = threads.submit(approve);
            assertThat(List.of(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
        }
        assertThat(visible()).isEqualTo(2);
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM exam_change_history",Integer.class)).isEqualTo(2);
    }

    @Test
    void sourceThresholdFreezesNextBatchAndResetRestoresDefault() {
        var plan = liveJson();
        collect(page(1,10));
        decide(only(Kind.FIRST_BATCH),Action.APPROVE);
        var current = policies.get(plan.id());
        policies.save(plan.id(),new MissingPolicy.Change(current.version(),new MissingPolicy.Values(10,1,100)),actor);
        collect(page(2,10));
        var alert = only(Kind.BULK_MISSING);
        assertThat(reviews.preview(alert.id()).missingSessionIds()).hasSize(1);
        assertThat(visible()).isEqualTo(10);
        decide(alert,Action.REJECT);
        policies.save(plan.id(),new MissingPolicy.Change(policies.get(plan.id()).version(),null),actor);
        collect(page(2,10));
        assertThat(pending(Kind.BULK_MISSING)).isEmpty();
        assertThat(sql.queryForObject("SELECT SUM(missing_count) FROM exam_session_source",Integer.class)).isOne();
    }

    @Test
    void freezesAtThirtyPercentAndDoesNotRefreshOnEmpty() {
        liveJson();
        collect(page(1,20));
        decide(only(Kind.FIRST_BATCH),Action.APPROVE);
        collect(page(7,20));
        var alert = only(Kind.BULK_MISSING);
        assertThat(reviews.preview(alert.id()).missingSessionIds()).hasSize(6);
        assertThat(sql.queryForObject("SELECT SUM(missing_count) FROM exam_session_source",Integer.class)).isZero();
        assertThat(visible()).isEqualTo(20);
        collect(page(1,0));
        conflict(() -> decide(alert,Action.APPROVE));
        decide(only(Kind.BULK_MISSING),Action.REJECT);
        assertThat(visible()).isEqualTo(20);
        assertThat(sql.queryForObject("SELECT SUM(missing_count) FROM exam_session_source",Integer.class)).isZero();
    }

    @Test
    void missingOneSuspendsOnlyItsCitationThenRestoresAndCancelsTheTask() {
        liveJson();
        collect(page(1,2));
        decide(only(Kind.FIRST_BATCH),Action.APPROVE);
        collect(page(1,3));
        assertThat(visible()).isEqualTo(3);
        collect(page(2,3));
        assertThat(pending(Kind.MISSING)).isEmpty();
        collect(page(2,3));
        var old = only(Kind.MISSING);
        collect(page(2,3));
        assertThat(visible()).isEqualTo(2);
        conflict(() -> decide(old,Action.APPROVE));
        collect(page(1,3));
        assertThat(visible()).isEqualTo(3);
        assertThat(pending(Kind.MISSING)).isEmpty();
        assertThat(reviews.preview(old.id()).task().status()).isEqualTo(State.CANCELLED);
    }
    private SessionData.Input manual(Long version) {
        return new SessionData.Input(scope.typeId(),null,scope.countryId(),null,null,null,
                LocalDate.of(2028,5,1),null,"Europe/Berlin",SessionData.Status.SCHEDULED,true,
                List.of(url),List.of(),version);
    }

    @Test
    void manualCheckIsLocalAndStaleBusinessVersionsAreRejected() {
        liveJson();
        var current = sessions.save(null,manual(null),actor);
        clock.time = START.plus(30,DAYS);
        reviews.manualChecks();
        reviews.manualChecks();
        var tasks = reviews.list(State.PENDING,Kind.MANUAL_CHECK,1,100);
        assertThat(tasks).hasSize(1);
        sessions.save(current.id(),manual(current.data().version()),actor);
        conflict(() -> decide(tasks.getFirst(),Action.APPROVE));
        reviews.manualChecks();
        assertThat(reviews.list(State.PENDING,Kind.MANUAL_CHECK,1,100)).isEmpty();
        clock.time = clock.time.plus(30,DAYS);
        reviews.manualChecks();
        var next = reviews.list(State.PENDING,Kind.MANUAL_CHECK,1,100).getFirst();
        decide(next,Action.DEFER);
        reviews.manualChecks();
        assertThat(reviews.list(State.PENDING,Kind.MANUAL_CHECK,1,100)).isEmpty();
        assertThat(http.calls).hasValue(0);
    }

    @Test
    void approvedBatchCannotSilentlyReplaceManualSessionAndConflictsAreVisible() throws Exception {
        liveJson();
        var current = sessions.save(null,manual(null),actor);
        collect(page(1,1));
        decide(only(Kind.FIRST_BATCH),Action.APPROVE);
        assertThat(sessions.get(current.id())).isEqualTo(current);
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        mvc.perform(get("/api/v1/admin/reviews")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/public/exams"))
                .andExpect(jsonPath("$.items[0].freshness").value("PENDING_REVIEW"));
        decide(only(Kind.CONFLICT),Action.REJECT);
        collect(page(1,1));
        assertThat(pending(Kind.CONFLICT)).isEmpty();
        assertThat(sessions.get(current.id())).isEqualTo(current);
    }

    @Test
    void registrationDatesUpdateInPlaceButChangedChannelsNeedReview() {
        var config = new SourceData.Settings(url,"DE",SourceData.Format.JSON,Map.ofEntries(
                Map.entry("rows","data"),Map.entry("country","country"),Map.entry("date","date"),
                Map.entry("examName","name"),Map.entry("cityOmitted","national"),Map.entry("total","count"),
                Map.entry("slotKey","key"),Map.entry("label","label"),Map.entry("method","method"),
                Map.entry("address","url"),Map.entry("startDate","open")),"uuuu-MM-dd",null);
        var plan = sources.create(new SourceData.Create(scope.id(),url,
                new SourceData.Draft("JSON",null,null,null,config)),actor);
        plan = sources.review(plan.id(),new SourceData.Review(plan.version(),true,true,true,true,
                "test","fixture",1,null),actor);
        sources.completeOnlineTest(sources.onlineTest(plan.id(),plan.version()),SourceData.Outcome.RECORDS);
        enable(plan);
        String initial = """
                {"count":1,"data":[{"name":"IELTS Academic","country":"DE","national":true,"date":"2028-05-01",
                "key":"public","label":"Public","method":"ONLINE","url":"/book","open":"2028-03-01"}]}
                """;
        collect(initial);
        decide(only(Kind.FIRST_BATCH),Action.APPROVE);
        long id = sql.queryForObject("SELECT id FROM visible_exam",Long.class);
        var updated = initial.replace("2028-03-01","2028-03-15");
        collect(updated);
        var changed = sessions.get(id);
        assertThat(changed.data().version()).isOne();
        assertThat(changed.data().windows().getFirst().startDate()).isEqualTo(LocalDate.of(2028,3,15));
        assertThat(sessions.history(id).getFirst().actorId()).isNull();
        collect(updated.replace("/book","/replacement"));
        assertThat(sessions.get(id)).isEqualTo(changed);
        var conflict = only(Kind.CONFLICT);
        collect(updated);
        assertThat(reviews.preview(conflict.id()).task().status()).isEqualTo(State.CANCELLED);
        assertThat(sessions.history(id)).hasSize(2);
    }

    @Test
    void publicationRollbackKeepsOriginalTaskAndRetryIsIdempotent() {
        liveJson();
        collect(page(1,2));
        var task = only(Kind.FIRST_BATCH);
        assertThatThrownBy(() -> reviews.decide(task.id(),new Decision(task.version(),task.businessVersion(),
                Action.APPROVE,null,null,null),actor)).isInstanceOf(ResponseStatusException.class);
        assertThat(only(Kind.FIRST_BATCH)).isEqualTo(task);
        assertThat(visible()).isZero();
        decide(task,Action.APPROVE);
        var taskId = sql.queryForObject("SELECT task_id FROM collection_batch WHERE id=?",Long.class,task.batchId());
        reviews.process(taskId);
        assertThat(visible()).isEqualTo(2);
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM exam_change_history",Integer.class)).isEqualTo(2);
    }
    @Test
    void decisionEndpointRequiresSessionCsrfAndBothVersions() throws Exception {
        liveJson();
        collect(page(1,2));
        var task = only(Kind.FIRST_BATCH);
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String path = "/api/v1/admin/reviews/" + task.id();
        var admin = user(new AdminPrincipal(admins.superAdmin()));
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).with(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.batch.url").value(url))
                .andExpect(jsonPath("$.rows.length()").value(2));
        mvc.perform(post(path+"/decision").with(admin)).andExpect(status().isForbidden());
        String body = """
                {"version":%d,"businessVersion":%d,"action":"APPROVE","archiveTimezone":"Europe/Berlin"}
                """;
        mvc.perform(post(path+"/decision").with(admin).with(csrf()).contentType("application/json")
                .content(body.formatted(task.version(),task.businessVersion()+1))).andExpect(status().isConflict());
        mvc.perform(post(path+"/decision").with(admin).with(csrf()).contentType("application/json")
                .content(body.formatted(task.version(),task.businessVersion())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));
        mvc.perform(get("/api/v1/public/exams")).andExpect(jsonPath("$.total").value(2));
    }

    @Test
    void firstConfirmedEmptyWaitsUntilRealRecordsAndDecisionRepairsAnomaly() {
        var draft = jsonDraft();
        sources.completeOnlineTest(sources.onlineTest(draft.id(),draft.version()),SourceData.Outcome.CONFIRMED_EMPTY);
        var plan = enable(draft);
        collect(page(1,0));
        assertThat(pending(Kind.FIRST_BATCH)).isEmpty();
        assertThat(sources.get(plan.id()).verification()).isEqualTo(SourceData.Verification.PENDING_FIRST_RECORD);
        collect(JSON);
        decide(only(Kind.FIRST_BATCH),Action.APPROVE);
        var anomaly = only(Kind.ANOMALY);
        var corrected = new SessionData.Input(scope.typeId(),null,scope.countryId(),null,null,null,
                LocalDate.of(2028,6,1),null,"Europe/Berlin",SessionData.Status.SCHEDULED,true,
                List.of(url),List.of(),null);
        reviews.decide(anomaly.id(),new Decision(anomaly.version(),anomaly.businessVersion(),Action.CORRECT,
                null,corrected,null),actor);
        assertThat(visible()).isEqualTo(2);
        assertThat(pending(Kind.ANOMALY)).isEmpty();
    }
}
