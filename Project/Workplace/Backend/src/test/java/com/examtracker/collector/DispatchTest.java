package com.examtracker.collector;

import com.examtracker.audit.AuditService;
import org.springframework.beans.factory.annotation.Autowired;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static com.examtracker.datasource.SourceData.*;
import static java.time.temporal.ChronoUnit.DAYS;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

@EnabledIfEnvironmentVariable(named = "EXAMTRACKER_TEST_DB", matches = "true")
class DispatchTest extends DispatchFixture {
    @Autowired AuditService audit;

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
                    return new CollectionProcessor.Result(Outcome.CONFIRMED_EMPTY);
                });
            }));
            for (var run : runs) run.get(15,TimeUnit.SECONDS);
        }
        assertThat(http.calls).hasValue(1);
        assertThat(calls).hasValue(2);
        assertThat(sources.get(draft.id()).draft().onlineTest().outcome()).isEqualTo(Outcome.CONFIRMED_EMPTY);
        var state = service.state(live.id());
        assertThat(state.collectionMode()).isEqualTo("CHROME");
        assertThat(state.onlineTestMode()).isNull();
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
    void forbiddenOnlineTestEndsBeforeParsingAndPreservesCooldown() {
        var draft = create(url, 1);
        service.request(draft.id(), draft.version(), Purpose.ONLINE_TEST, actor);
        http.response = new CollectionTransport.Response(403, null, new byte[0]);
        assertThat(worker.runOne((id, permit, body, checkpoint) -> fail("403 entered parser"))).isTrue();
        var state = service.state(draft.id());
        assertThat(state.onlineTestMode()).isEqualTo("CHROME");
        assertThat(state.collectionMode()).isNull();
        var task = state.recent().getFirst();
        assertThat(task.status()).isEqualTo("FAILED");
        assertThat(task.phase()).isEqualTo("FETCHING");
        assertThat(task.reason()).isEqualTo("ACCESS_DENIED");
        assertThat(state.onlineTest().lastHttpStatus()).isEqualTo(403);
        assertThat(state.onlineTest().nextAllowedAt()).isEqualTo(START.plus(1, DAYS));
        assertThat(samples.available()).isEmpty();
        var checked = sources.get(draft.id());
        assertThat(checked.draft().onlineTest().outcome()).isEqualTo(Outcome.FAILED);
        assertThatThrownBy(() -> sources.publish(checked.id(), checked.version(), actor))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.request(checked.id(), checked.version(), Purpose.ONLINE_TEST, actor))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(429));
        assertThat(http.calls).hasValue(1);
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
        worker.runOne((id,permit,body,checkpoint) -> new CollectionProcessor.Result(Outcome.FAILED));
        assertThat(service.state(second.id()).schedule().pausedReason()).isEqualTo("STRUCTURE_CHANGED");
        assertThat(service.state(second.id()).recent().getFirst().phase()).isEqualTo("PARSING");
    }

    @Test
    void schedulerRunsOnItsOwnPoolAndKeepsWebThreadOutOfTransport() throws Exception {
        var beans = new DefaultListableBeanFactory();
        var parsed = new CountDownLatch(1);
        CollectionProcessor parser = (id, permit, body, checkpoint) -> {
            assertThat(Thread.currentThread().getName()).startsWith("collection-worker-");
            parsed.countDown();
            return new CollectionProcessor.Result(Outcome.RECORDS);
        };
        beans.registerSingleton("parser", parser);
        var scheduler = new CollectionScheduler(db,audit,service,worker,beans.getBeanProvider(CollectionProcessor.class));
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
        assertThat(sql.queryForObject("SELECT TIMESTAMPDIFF(SECOND,observed_at,created_at) FROM reviewable_batch",Integer.class))
                .isEqualTo(60);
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
        samples.manual(draft.id(),draft.draft().hash(),java.util.List.of(http.response.body()));
        enable(draft);
        assertThat(worker.runOne(processor)).isFalse();
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM collection_batch",Integer.class)).isZero();
        assertThat(http.calls).hasValue(1);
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
        assertThat(samples.preview(permit).getFirst()).containsExactly(http.response.body());
        assertThat(samples.preview(permit).getFirst()).isNotSameAs(http.response.body());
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
