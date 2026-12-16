package com.examtracker.collector;

import com.examtracker.datasource.PagePolicy;
import com.examtracker.security.AdminPrincipal;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import static com.examtracker.datasource.SourceData.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@EnabledIfEnvironmentVariable(named="EXAMTRACKER_TEST_DB",matches="true")
class PagedCollectionTest extends DispatchFixture {
    @Autowired WebApplicationContext context;
    private final String first = url + "&page=1";
    private final String second = url + "&page=2";

    private Draft grouped(String address, String maximum) {
        var rules = new HashMap<>(Map.of("groups","centres","rows","dates","adapterFormat","JSON",
                "country","group:country","examName","group:test","date","day","cityOmitted","national",
                "total","total","next","hasMore"));
        rules.putAll(Map.of("pageParam","page","maxPages",maximum,"pageNumber","number","pageCount","pages"));
        return new Draft("Test",null,null,null,new Settings(address,"DE",Format.ADAPTER,rules,"uuuu-MM-dd",null));
    }

    private String page(int number,int count) {
        return """
            {"number":%d,"pages":%d,"hasMore":%s,"total":1,
             "centres":[{"country":"DE","test":"IELTS Academic","dates":[{"day":"2028-03-%02d","national":true}]}]}
            """.formatted(number,count,number<count,number);
    }

    private Detail start() {
        var p = sources.create(new Create(scope.id(),url,grouped(first,"3")),actor);
        var d = sources.review(p.id(),new Review(p.version(),true,true,true,true,"test","test",1,null),actor);
        service.request(d.id(),d.version(),Purpose.ONLINE_TEST,actor);
        http.during = () -> {
            respond(page(http.calls.get(),2));
            clock.time = clock.time.plusSeconds(11);
        };
        return d;
    }

    @Test
    void multiFileSamplesUseByteLengthsAndCannotCertifyAnOnlineTest() throws Exception {
        var p = sources.create(new Create(scope.id(),url,grouped(first,"3")),actor);
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var admin = user(new AdminPrincipal(admins.superAdmin()));
        var path = "/api/v1/admin/sources/" + p.id() + "/sample";
        var one = page(1,2).replace("\"number\":1","\"说明\":1,\"number\":1");
        var two = page(2,2);
        var body = (one+two).getBytes(UTF_8);
        var sizes = one.getBytes(UTF_8).length + "," + two.getBytes(UTF_8).length;
        mvc.perform(post(path).with(admin).with(csrf()).param("version","0").param("pageSizes",sizes)
                .contentType("application/octet-stream").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(2));
        for (var bad : List.of("1,1","0,1","1,2147483647","1,2,3,4"))
            mvc.perform(post(path).with(admin).with(csrf()).param("version","0").param("pageSizes",bad)
                    .contentType("application/octet-stream").content(body)).andExpect(status().isBadRequest());
        mvc.perform(post(path+"/reparse").with(admin).with(csrf()).param("version","0"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(2));
        assertThat(sources.get(p.id()).draft().onlineTest()).isNull();
        assertThat(http.calls).hasValue(0);
        samples.clear(p.id());
    }

    @Test
    void oneCompleteSnapshotWithPerPageClockAndReusableCache() {
        var draft = start();
        assertThat(worker.runOne(processor)).isTrue();
        assertThat(http.calls).hasValue(2);
        assertThat(db.access(RequestTarget.of(second).hash()).nextAllowedAt()).isEqualTo(START.plusSeconds(86411));
        var tested = sources.get(draft.id());
        assertThat(tested.draft().onlineTest().outcome()).isEqualTo(Outcome.RECORDS);
        assertThat(samples.preview(sources.onlineTest(draft.id(),tested.version()))).hasSize(2);
        var live = enable(draft);
        assertThat(worker.runOne(processor)).isTrue();
        assertThat(http.calls).hasValue(2);
        assertThat(sources.evidence(live.id(),live.version()).firstReview().validRows()).isEqualTo(2);
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM visible_exam",Integer.class)).isZero();
    }

    @Test
    void sharedPageFetchDoesNotExpandAnotherPlansPermission() {
        var longer = start();
        var other = sources.create(new Create(scope.id(),url+"&short",grouped(first,"2")),actor);
        var shorter = sources.review(other.id(),new Review(other.version(),true,true,true,true,"test","test",1,null),actor);
        service.request(shorter.id(),shorter.version(),Purpose.ONLINE_TEST,actor);
        http.during = () -> {
            respond(page(http.calls.get(),3));
            clock.time = clock.time.plusSeconds(11);
        };
        worker.runOne(processor);
        assertThat(http.calls).hasValue(3);
        assertThat(sources.get(shorter.id()).draft().onlineTest().outcome()).isEqualTo(Outcome.FAILED);
        assertThat(sources.get(longer.id()).draft().onlineTest().outcome()).isEqualTo(Outcome.RECORDS);
        assertThat(samples.available()).containsExactly(longer.id());
    }

    @Test
    void alteredOrRepeatedPageCannotAuthorizePublication() {
        var draft = start();
        http.during = () -> { respond(page(1,2)); clock.time = clock.time.plusSeconds(11); };
        worker.runOne(processor);
        assertThat(http.calls).hasValue(2);
        var p = sources.get(draft.id());
        assertThat(p.draft().onlineTest().outcome()).isEqualTo(Outcome.FAILED);
        assertThat(samples.available()).isEmpty();
        assertThatThrownBy(() -> sources.publish(p.id(),p.version(),actor)).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void laterRateLimitAppliesToBothUrlsWithoutCachingFirstPage() {
        var draft = start();
        http.during = () -> {
            if (http.calls.get() == 1) {
                respond(page(1,2));
                clock.time = clock.time.plusSeconds(11);
            } else http.response = new CollectionTransport.Response(429,"172800",new byte[0]);
        };
        worker.runOne(processor);
        assertThat(http.calls).hasValue(2);
        for (var target : List.of(first,second)) {
            var state = db.access(RequestTarget.of(target).hash());
            assertThat(state.nextAllowedAt()).isEqualTo(START.plusSeconds(172811));
            assertThat(state.lastSuccessAt()).isNull();
        }
        assertThat(service.state(draft.id()).recent().getFirst().reason()).isEqualTo("RATE_LIMIT");
        assertThat(samples.available()).isEmpty();
    }

    @Test
    void capAndPermissionCoverAllPages() {
        var draft = start();
        http.during = () -> respond(page(1,4));
        worker.runOne(processor);
        assertThat(http.calls).hasValue(1);
        var edited = sources.edit(draft.id(),new Edit(sources.get(draft.id()).version(),grouped(first,"4")),actor);
        assertThat(edited.draftPermission()).isNull();
        assertThat(edited.draft().onlineTest()).isNull();
        for (var bad : List.of(first+"&page=1",url+"&page=0",url+"&page=1&x=1",url+"&%70age=2&page=1"))
            assertThatThrownBy(() -> PagePolicy.from(grouped(bad,"4").custom())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void revocationStopsBeforeNextRequest() {
        var draft = start();
        http.during = () -> {
            respond(page(1,2));
            sources.revoke(draft.id(),draft.version(),actor);
        };
        worker.runOne(processor);
        assertThat(http.calls).hasValue(1);
        assertThat(db.access(RequestTarget.of(second).hash())).isNull();
        assertThat(samples.available()).isEmpty();
    }

    @Test
    void secondPageRespectsPriorReservationAndNeverAcceptsPartialData() {
        var other = create(second,1);
        service.request(other.id(),other.version(),Purpose.ONLINE_TEST,actor);
        worker.runOne(RECORDS);
        clock.time = START.plusSeconds(15);
        var draft = start();
        http.during = () -> { respond(page(1,2)); clock.time = clock.time.plusSeconds(11); };
        worker.runOne(processor);
        assertThat(http.calls).hasValue(2);
        assertThat(service.state(draft.id()).recent().getFirst().reason()).isEqualTo("RATE_LIMIT");
        assertThat(sources.get(draft.id()).draft().onlineTest().outcome()).isEqualTo(Outcome.FAILED);
    }
}
