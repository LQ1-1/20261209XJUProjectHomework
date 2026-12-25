package com.examtracker.collector;

import com.examtracker.admin.AdminMapper;
import com.examtracker.datasource.SourceService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static com.examtracker.datasource.SourceData.*;
import static org.assertj.core.api.Assertions.*;

@Import(DispatchFixture.Config.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "examtracker.collection.enabled=false")
abstract class DispatchFixture {
    static final Instant START = Instant.parse("2026-12-15T00:00:00Z");
    static final CollectionProcessor RECORDS = (id, permit, body, checkpoint) -> Outcome.RECORDS;

    static class TestClock extends Clock {
        volatile Instant time = START;
        public Instant instant() { return time; }
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return Clock.fixed(time, zone); }
    }

    static class Transport implements CollectionTransport {
        @Override public Mode mode() { return Mode.CHROME; }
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
    Long fixtureType;
    final String host = UUID.randomUUID() + ".example.org";
    final String url = "https://" + host + "/list?country=DE";

    String examType() { return "IELTS Academic"; }

    @BeforeEach
    void setup() {
        clock.time = START;
        http.calls.set(0);
        http.response = new CollectionTransport.Response(200, null, new byte[]{1});
        http.during = () -> {};
        actor = admins.superAdmin().getId();
        long country = sql.queryForObject("SELECT id FROM country WHERE code='DE'", Long.class);
        long type = sql.queryForObject("SELECT id FROM exam_type WHERE name=?", Long.class, examType());
        if (sql.update("INSERT IGNORE INTO supported_exam_type VALUES(?)",type)==1) fixtureType = type;
        scope = sources.saveScope(new ScopeInput(country, type, 7, true, null), actor);
    }

    // Real commits are needed for competing workers. Remove only this test's own scope and URLs.
    @AfterEach
    void cleanup() {
        if (fixtureType != null) sql.update("DELETE FROM supported_exam_type WHERE type_id=?",fixtureType);
        if (scope == null) return;
        sql.update("DELETE FROM collection_host WHERE host=?", host);
        sql.update("""
            DELETE r FROM source_request_state r JOIN collection_task t ON t.id=r.last_task_id WHERE t.host=?
            """, host);
        for (var plan : sources.list(scope.id())) {
            samples.clear(plan.id());
            sql.update("DELETE r FROM review_task r JOIN collection_batch b ON b.id=r.batch_id WHERE b.plan_id=?",plan.id());
            for (long session : sql.queryForList(
                    "SELECT session_id FROM exam_session_source WHERE source_id=?",Long.class,plan.sourceId())) {
                sql.update("DELETE FROM review_task WHERE session_id=?",session);
                sql.update("DELETE FROM exam_change_history WHERE session_id=?",session);
                sql.update("DELETE FROM registration_window WHERE session_id=?",session);
                sql.update("DELETE FROM exam_session_source WHERE session_id=?",session);
                sql.update("DELETE FROM exam_session WHERE id=?",session);
            }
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

    static final String JSON = """
            {"count":3,"data":[
            {"country":"FR","city":"ignored","body":"unrelated"},
            {"country":"DE","name":"IELTS Academic","date":"2028-05-04","national":true,
             "registrationEnd":"never-store","announcement":"never-store"},
            {"country":"DE","name":"IELTS Academic","date":"2028-06-01","city":"Unknown"}]}
            """;

    Detail jsonDraft() {
        var settings = new Settings(url,"DE",Format.JSON, Map.of("rows","data","country","country","date","date",
                "examName","name","city","city","cityOmitted","national","total","count"),"uuuu-MM-dd",null);
        var p = sources.create(new Create(scope.id(),url,new Draft("JSON",null,null,null,settings)),actor);
        return sources.review(p.id(),new Review(p.version(),true,true,true,true,"test","fixture",1,null),actor);
    }

    Detail enable(Detail draft) {
        var published = sources.publish(draft.id(),sources.get(draft.id()).version(),actor);
        return sources.enable(published.id(),new Switch(published.version(),true),actor);
    }

    void respond(String page) {
        http.response = new CollectionTransport.Response(200,null,page.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    Detail liveJson() {
        var draft = jsonDraft();
        sources.completeOnlineTest(sources.onlineTest(draft.id(),draft.version()),Outcome.RECORDS);
        return enable(draft);
    }

}
