package com.examtracker.collector;

import com.examtracker.admin.AdminMapper;
import com.examtracker.datasource.SourceService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static com.examtracker.datasource.SourceData.*;
import static java.time.temporal.ChronoUnit.DAYS;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "examtracker.collection.enabled=false")
@EnabledIfEnvironmentVariable(named = "EXAMTRACKER_TEST_DB", matches = "true")
class DispatchTest {
    static final Instant START = Instant.parse("2026-12-15T00:00:00Z");
    static final CollectionProcessor RECORDS = (id, permit, body, checkpoint) -> Outcome.RECORDS;

    static class TestClock extends Clock {
        volatile Instant time = START;
        public Instant instant() { return time; }
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return Clock.fixed(time, zone); }
    }

    static class Transport implements CollectionTransport {
        final AtomicInteger calls = new AtomicInteger();
        Response response = new Response(200, null, new byte[]{1});
        Runnable during = () -> {};
        @Override
        public Response get(long id, String url) {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            calls.incrementAndGet();
            during.run();
            return response;
        }
    }

    @TestConfiguration
    static class Config {
        @Bean @Primary TestClock time() { return new TestClock(); }
        @Bean @Primary Transport transport() { return new Transport(); }
    }

    @Autowired SourceService sources;
    @Autowired DispatchService service;
    @Autowired DispatchMapper db;
    @Autowired CollectionWorker worker;
    @Autowired CollectionProcessor processor;
    @Autowired SampleCache samples;
    @Autowired RequestGate gate;
    @Autowired AdminMapper admins;
    @Autowired JdbcTemplate sql;
    @Autowired TestClock clock;
    @Autowired Transport http;
    long actor;
    Scope scope;
    final String host = UUID.randomUUID() + ".example.org";
    final String url = "https://" + host + "/list?country=DE";

    @BeforeEach
    void setup() {
        clock.time = START;
        http.calls.set(0);
        http.response = new CollectionTransport.Response(200, null, new byte[]{1});
        http.during = () -> {};
        actor = admins.superAdmin().getId();
        long country = sql.queryForObject("SELECT id FROM country WHERE code='DE'", Long.class);
        long type = sql.queryForObject("SELECT id FROM exam_type WHERE name='IELTS Academic'", Long.class);
        scope = sources.saveScope(new ScopeInput(country, type, 7, true, null), actor);
    }

    // Real commits are needed for competing workers. Remove only this test's own scope and URLs.
    @AfterEach
    void cleanup() {
        if (scope == null) return;
        sql.update("DELETE FROM collection_host WHERE host=?", host);
        sql.update("""
            DELETE r FROM source_request_state r JOIN collection_task t ON t.id=r.last_task_id WHERE t.host=?
            """, host);
        for (var plan : sources.list(scope.id())) {
            samples.clear(plan.id());
            sql.update("DELETE e FROM exam_staging e JOIN collection_batch b ON e.batch_id=b.id WHERE b.plan_id=?",plan.id());
            sql.update("DELETE FROM collection_batch WHERE plan_id=?",plan.id());
            sql.update("DELETE FROM collection_task WHERE plan_id=?",plan.id());
            sql.update("DELETE FROM collection_schedule WHERE plan_id=?",plan.id());
            sql.update("UPDATE source_plan SET enabled=FALSE,live_permission_id=NULL WHERE id=?",plan.id());
            sql.update("DELETE FROM source_permission WHERE plan_id=?",plan.id());
            sql.update("DELETE FROM source_plan WHERE id=?",plan.id());
            sql.update("DELETE FROM source_verification WHERE source_id=?",plan.sourceId());
            sql.update("DELETE FROM data_source WHERE id=?",plan.sourceId());
        }
        sql.update("DELETE FROM collection_scope WHERE id=?",scope.id());
    }

    Draft draft(String address) {
        return new Draft("Isolated", null, null, null, new Settings(address,"DE",Format.HTML,
                Map.of("rows","table"),"uuuu-MM-dd",null));
    }

    Detail create(String address, int days) {
        var p = sources.create(new Create(scope.id(),url + "&ref=" + UUID.randomUUID(),draft(address)),actor);
        return sources.review(p.id(),new Review(p.version(),true,true,true,true,"test","fixture",days,null),actor);
    }

    Detail live(String address, int days) {
        var p = create(address,days);
        sources.completeOnlineTest(sources.onlineTest(p.id(),p.version()),Outcome.RECORDS);
        p = sources.publish(p.id(),sources.get(p.id()).version(),actor);
        return sources.enable(p.id(),new Switch(p.version(),true),actor);
    }

    @Test
    void concurrentWorkersReserveOnceAndFanOutToTestAndCollection() throws Exception {
        var live = live(url,1);
        var draft = create("https://" + host + ":443/a/../list?country=DE",3);
        var queued = service.request(draft.id(),draft.version(),Purpose.ONLINE_TEST,actor);
        assertThat(queued.priority()).isOne();
        var calls = new AtomicInteger();
        var start = new CyclicBarrier(6);
        try (var threads = Executors.newFixedThreadPool(6)) {
            List<Future<Boolean>> runs = new ArrayList<>();
            for (int i=0;i<6;i++) runs.add(threads.submit(() -> {
                start.await(5,TimeUnit.SECONDS);
                return worker.runOne((id, permit, body, checkpoint) -> {
                    calls.incrementAndGet();
                    return Outcome.CONFIRMED_EMPTY;
                });
            }));
            for (var run : runs) run.get(15,TimeUnit.SECONDS);
        }
        assertThat(http.calls).hasValue(1);
        assertThat(calls).hasValue(2);
        assertThat(sources.get(draft.id()).draft().onlineTest().outcome()).isEqualTo(Outcome.CONFIRMED_EMPTY);
        var state = service.state(live.id());
        assertThat(state.recent().getFirst().status()).isEqualTo("SUCCESS");
        assertThat(state.collection().nextAllowedAt()).isEqualTo(START.plus(3,DAYS));
        assertThat(state.schedule().nextRunAt()).isEqualTo(START.plus(7,DAYS));
        assertThatThrownBy(() -> service.request(live.id(),live.version(),Purpose.COLLECTION,actor))
                .isInstanceOfSatisfying(ResponseStatusException.class,e -> assertThat(e.getStatusCode().value()).isEqualTo(429));
    }

    @Test
    void manualPromotionHostSpacingAndDraftIsolation() {
        var a = live(url,1);
        var b = live(url+"&page=2",1);
        var manual = service.request(b.id(),b.version(),Purpose.COLLECTION,actor);
        assertThat(db.candidate(START).id()).isEqualTo(manual.id());
        http.during = () -> sources.edit(b.id(), new Edit(b.version(), draft(url + "&changed=1")), actor);
        assertThat(worker.runOne(RECORDS)).isTrue();
        assertThat(service.state(b.id()).schedule().lastSuccessAt()).isEqualTo(START);
        assertThat(worker.runOne(RECORDS)).isFalse();
        clock.time = START.plusSeconds(10);
        http.during = () -> {};
        assertThat(worker.runOne(RECORDS)).isTrue();
        assertThat(service.state(a.id()).collection().lastSuccessAt()).isEqualTo(clock.time);
        assertThat(http.calls).hasValue(2);
    }

    @Test
    void revokedDuringFetchCannotParseAndDoesNotClearCooldown() {
        var p = live(url,1);
        http.during = () -> sources.revoke(p.id(),p.version(),actor);
        assertThat(worker.runOne((id, permit, body, checkpoint) -> fail("must not parse"))).isTrue();
        var state = service.state(p.id());
        assertThat(state.recent().getFirst().status()).isEqualTo("CANCELLED");
        assertThat(state.schedule().consecutiveFailures()).isZero();
        assertThat(state.collection().lastSuccessAt()).isNull();
        assertThat(state.collection().nextAllowedAt()).isEqualTo(START.plus(1,DAYS));
    }

    @Test
    void staleOnlineTicketCannotCertifyAnEditedDraft() {
        var p = create(url,1);
        service.request(p.id(),p.version(),Purpose.ONLINE_TEST,actor);
        http.during = () -> sources.edit(p.id(), new Edit(p.version(),draft(url+"&page=3")),actor);
        worker.runOne(RECORDS);
        assertThat(sources.get(p.id()).draft().onlineTest()).isNull();
        assertThat(service.state(p.id()).recent().getFirst().status()).isEqualTo("CANCELLED");
    }

    @Test
    void retryAfterSurvivesDisableAndThreeTemporaryFailuresPauseOnlyThePlan() {
        var p = live(url,1);
        http.response = new CollectionTransport.Response(429,"172800",null);
        assertThat(worker.runOne(RECORDS)).isTrue();
        assertThat(service.state(p.id()).collection().nextAllowedAt()).isEqualTo(START.plus(2,DAYS));
        var off = sources.enable(p.id(),new Switch(p.version(),false),actor);
        sources.enable(p.id(),new Switch(off.version(),true),actor);
        clock.time = START.plus(1,DAYS);
        assertThat(worker.runOne(RECORDS)).isFalse();
        http.response = new CollectionTransport.Response(503,null,null);
        for (int i=2;i<5;i++) {
            clock.time = START.plus(i,DAYS);
            db.due(clock.time).forEach(service::schedule);
            assertThat(worker.runOne(RECORDS)).isTrue();
            assertThat(worker.runOne(RECORDS)).isFalse();
        }
        var state = service.state(p.id());
        assertThat(state.schedule().pausedReason()).isEqualTo("TEMPORARY");
        assertThat(state.schedule().nextRunAt()).isNull();
        assertThat(state.collection().lastSuccessAt()).isNull();
        assertThat(http.calls).hasValue(4);
    }

    @Test
    void restartSkipsOverdueCyclesDoesNotReplayAnInterruptedFetch() {
        var p = live(url,1);
        var job = db.candidate(START);
        gate.reserve(List.of(gate.eligible(job)));
        clock.time = START.plus(15,DAYS);
        service.recover();
        var state = service.state(p.id());
        assertThat(state.schedule().nextRunAt()).isEqualTo(START.plus(21,DAYS));
        assertThat(state.recent().getFirst().status()).isEqualTo("INTERRUPTED");
        assertThat(state.collection().nextAllowedAt()).isEqualTo(START.plus(1,DAYS));
        assertThat(db.due(clock.time)).isEmpty();
        assertThat(worker.runOne(RECORDS)).isFalse();
        assertThat(http.calls).hasValue(0);
    }

    @Test
    void approvedTestArrivingDuringFetchJoinsWithoutAnotherRequest() {
        var live = live(url,1);
        var late = create(url,1);
        http.during = () -> {
            var attached = service.request(late.id(),late.version(),Purpose.ONLINE_TEST,actor);
            assertThat(attached.status()).isEqualTo("RUNNING");
            assertThat(attached.requestId()).isEqualTo(service.state(live.id()).recent().getFirst().requestId());
        };
        assertThat(worker.runOne(RECORDS)).isTrue();
        assertThat(sources.get(late.id()).draft().onlineTest().outcome()).isEqualTo(Outcome.RECORDS);
        assertThat(http.calls).hasValue(1);
    }

    @Test
    void stricterPermissionDefersSharedUrlWithoutBlockingOtherWork() {
        var first = live(url,1);
        assertThat(worker.runOne(RECORDS)).isTrue();
        clock.time = START.plus(1,DAYS);
        live(url,3);
        service.request(first.id(),first.version(),Purpose.COLLECTION,actor);
        var other = live(url + "&page=3",1);
        assertThat(db.candidate(clock.time).planId()).isEqualTo(other.id());
        assertThat(worker.runOne(RECORDS)).isTrue();
        assertThat(worker.runOne(RECORDS)).isFalse();
        clock.time = START.plus(3,DAYS);
        assertThat(worker.runOne(RECORDS)).isTrue();
        assertThat(service.state(first.id()).collection().nextAllowedAt()).isEqualTo(START.plus(6,DAYS));
    }

    @Test
    void checkpointRejectsScopeDisabledAfterParsing() {
        var plan = live(url,1);
        worker.runOne((id, permit, body, checkpoint) -> {
            sources.saveScope(new ScopeInput(scope.countryId(),scope.typeId(),7,false,scope.version()),actor);
            checkpoint.enter(CollectionProcessor.Phase.STAGING);
            return fail("staging must not run");
        });
        var state = service.state(plan.id());
        assertThat(state.recent().getFirst().status()).isEqualTo("CANCELLED");
        assertThat(state.collection().lastSuccessAt()).isNull();
        assertThat(state.schedule().nextRunAt()).isNull();
    }

    @Test
    void deniedOrChangedContentPausesWithoutOverwritingPreviousSuccess() {
        var plan = live(url,1);
        worker.runOne(RECORDS);
        clock.time = START.plus(7,DAYS);
        db.due(clock.time).forEach(service::schedule);
        http.response = new CollectionTransport.Response(403,null,null);
        worker.runOne(RECORDS);
        var state = service.state(plan.id());
        assertThat(state.schedule().pausedReason()).isEqualTo("ACCESS_DENIED");
        assertThat(state.collection().lastSuccessAt()).isEqualTo(START);
        assertThat(state.collection().lastHttpStatus()).isEqualTo(403);
        assertThatThrownBy(() -> service.request(plan.id(),plan.version(),Purpose.COLLECTION,actor))
                .isInstanceOf(ResponseStatusException.class);
        var second = live(url + "&page=2",1);
        clock.time = clock.time.plusSeconds(10);
        http.response = new CollectionTransport.Response(200,null,new byte[0]);
        worker.runOne((id,permit,body,checkpoint) -> Outcome.FAILED);
        assertThat(service.state(second.id()).schedule().pausedReason()).isEqualTo("STRUCTURE_CHANGED");
    }

    @Test
    void schedulerRunsOnItsOwnPoolAndKeepsWebThreadOutOfTransport() throws Exception {
        var beans = new DefaultListableBeanFactory();
        var parsed = new CountDownLatch(1);
        CollectionProcessor parser = (id, permit, body, checkpoint) -> {
            assertThat(Thread.currentThread().getName()).startsWith("collection-worker-");
            parsed.countDown();
            return Outcome.RECORDS;
        };
        beans.registerSingleton("parser", parser);
        var scheduler = new CollectionScheduler(db,service,worker,beans.getBeanProvider(CollectionProcessor.class));
        var p = create(url,1);
        scheduler.start();
        try {
            service.request(p.id(),p.version(),Purpose.ONLINE_TEST,actor);
            scheduler.wake();
            assertThat(parsed.await(5,TimeUnit.SECONDS)).isTrue();
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                    assertThat(service.state(p.id()).onlineTest().lastSuccessAt()).isEqualTo(START));
        } finally {
            scheduler.close();
        }
        assertThat(http.calls).hasValue(1);
        assertThat(sources.get(p.id()).draft().onlineTest().outcome()).isEqualTo(Outcome.RECORDS);
    }
    private static final String JSON = """
            {"count":3,"data":[
            {"country":"FR","city":"ignored","body":"unrelated"},
            {"country":"DE","name":"IELTS Academic","date":"2028-05-04","national":true,
             "registrationEnd":"never-store","announcement":"never-store"},
            {"country":"DE","name":"IELTS Academic","date":"2028-06-01","city":"Unknown"}]}
            """;

    private Detail jsonDraft() {
        var settings = new Settings(url,"DE",Format.JSON, Map.of("rows","data","country","country","date","date",
                "examName","name","city","city","cityOmitted","national","total","count"),"uuuu-MM-dd",null);
        var p = sources.create(new Create(scope.id(),url,new Draft("JSON",null,null,null,settings)),actor);
        return sources.review(p.id(),new Review(p.version(),true,true,true,true,"test","fixture",1,null),actor);
    }

    private Detail enable(Detail draft) {
        var published = sources.publish(draft.id(),sources.get(draft.id()).version(),actor);
        return sources.enable(published.id(),new Switch(published.version(),true),actor);
    }

    private void respond(String page) {
        http.response = new CollectionTransport.Response(200,null,page.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    void verifiedCacheReprocessesUnderLivePermitWithoutChangingTheExternalClock() {
        var draft = jsonDraft();
        respond(JSON);
        service.request(draft.id(),draft.version(),Purpose.ONLINE_TEST,actor);
        assertThat(worker.runOne(processor)).isTrue();
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM collection_batch",Integer.class)).isZero();
        clock.time = START.plusSeconds(60);
        var p = enable(draft);
        assertThat(worker.runOne(processor)).isTrue();
        assertThat(http.calls).hasValue(1);
        assertThat(service.state(p.id()).collection().lastSuccessAt()).isEqualTo(START);
        assertThat(sql.queryForObject("SELECT record_count FROM reviewable_batch",Integer.class)).isEqualTo(2);
        assertThat(sql.queryForObject("SELECT valid_count FROM reviewable_batch",Integer.class)).isOne();
        assertThat(sql.queryForObject("SELECT issue_count FROM reviewable_batch",Integer.class)).isOne();
        assertThat(sql.queryForList("SELECT normalized_data FROM exam_staging",String.class))
                .allSatisfy(row -> assertThat(row).doesNotContain("never-store","ignored","registrationEnd","announcement"));
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM exam_session",Integer.class)).isZero();
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM city WHERE name_en='Unknown'",Integer.class)).isZero();
        assertThat(samples.available()).isEmpty();
    }

    @Test
    void expiredOnlineSampleCannotBeReplacedByAManualOne() {
        var draft = jsonDraft();
        respond(JSON);
        service.request(draft.id(),draft.version(),Purpose.ONLINE_TEST,actor);
        worker.runOne(processor);
        clock.time = START.plusSeconds(1800);
        samples.manual(draft.id(),draft.draft().hash(),http.response.body());
        enable(draft);
        assertThat(worker.runOne(processor)).isFalse();
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM collection_batch",Integer.class)).isZero();
        assertThat(http.calls).hasValue(1);
    }

    private Detail liveJson() {
        var draft = jsonDraft();
        sources.completeOnlineTest(sources.onlineTest(draft.id(),draft.version()),Outcome.RECORDS);
        return enable(draft);
    }

    @Test
    void countMismatchIsIsolatedAndNeverBecomesAReviewableBatch() {
        var p = liveJson();
        respond(JSON.replace("\"count\":3","\"count\":4"));
        worker.runOne(processor);
        assertThat(sql.queryForObject("SELECT reason FROM collection_batch WHERE status='QUARANTINED'",String.class))
                .isEqualTo("COUNT_MISMATCH");
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM reviewable_batch",Integer.class)).isZero();
        assertThat(service.state(p.id()).collection().lastSuccessAt()).isNull();
    }

    @Test
    void failedValidationRollsBackTheWholeBatch() {
        liveJson();
        respond(JSON);
        worker.runOne((id,p,body,checkpoint) -> processor.process(id,p,body,phase -> {
            checkpoint.enter(phase);
            if (phase == CollectionProcessor.Phase.VALIDATING) throw new IllegalStateException("test interruption");
        }));
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM collection_batch",Integer.class)).isZero();
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM exam_staging",Integer.class)).isZero();
    }

    @Test
    void recoveryOnlyRestoresAnAuthorizedCompleteLocalValidation() {
        var p = liveJson();
        respond(JSON);
        worker.runOne(processor);
        long id = service.state(p.id()).recent().getFirst().id();
        sql.update("UPDATE collection_task SET status='RUNNING',phase='VALIDATING' WHERE id=?",id);
        service.recover();
        processor.recover();
        assertThat(service.state(p.id()).recent().getFirst().reason()).isEqualTo("RECOVERED_LOCAL");
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM reviewable_batch",Integer.class)).isOne();
        sql.update("UPDATE collection_task SET status='RUNNING',phase='STAGING' WHERE id=?",id);
        service.recover();
        processor.recover();
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM reviewable_batch",Integer.class)).isZero();
        assertThat(sql.queryForObject("SELECT status FROM collection_batch WHERE task_id=?",String.class,id))
                .isEqualTo("QUARANTINED");
        assertThat(http.calls).hasValue(1);
    }

    @Test
    void onlinePreviewRequiresUnchangedPermissionAndIsClearedOnRevocation() {
        var draft = jsonDraft();
        respond(JSON);
        service.request(draft.id(),draft.version(),Purpose.ONLINE_TEST,actor);
        worker.runOne(processor);
        var result = sources.get(draft.id());
        var permit = sources.onlineTest(result.id(),result.version());
        assertThat(samples.preview(permit)).containsExactly(http.response.body());
        assertThat(samples.preview(permit)).isNotSameAs(http.response.body());
        sources.revoke(result.id(),result.version(),actor);
        assertThat(samples.preview(permit)).isNull();
        assertThatThrownBy(() -> sources.onlineTest(result.id(),result.version())).isInstanceOf(ResponseStatusException.class);
        assertThat(http.calls).hasValue(1);
    }

    @Test
    void partialOnlineResultsNeverAuthorizePublicationOrCreateCacheEntries() {
        var p = jsonDraft();
        respond(JSON.replace("\"count\":3","\"count\":4"));
        service.request(p.id(),p.version(),Purpose.ONLINE_TEST,actor);
        worker.runOne(processor);
        var checked = sources.get(p.id());
        assertThat(checked.draft().onlineTest().outcome()).isEqualTo(Outcome.FAILED);
        assertThatThrownBy(() -> sources.publish(checked.id(),checked.version(),actor))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(samples.available()).isEmpty();
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM collection_batch",Integer.class)).isZero();
    }
}
