package com.examtracker.collector;

import com.examtracker.review.ReviewService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import java.util.Map;

import static com.examtracker.datasource.SourceData.*;
import static com.examtracker.review.ReviewData.*;
import static org.assertj.core.api.Assertions.assertThat;

// A synthetic single-page contract, independent of any centre's actual markup or access policy.
@EnabledIfEnvironmentVariable(named = "EXAMTRACKER_TEST_DB", matches = "true")
class GoetheSourceTest extends DispatchFixture {
    @Autowired ReviewService reviews;

    @Override String examType() { return "Goethe-Zertifikat"; }

    @Test
    void onlineTestReportsMissingLocationsWithoutPublishingOrCaching() {
        var settings = new Settings(url,"DE",Format.HTML,Map.of(
                "rows","article","country","::attr(data-country)","examName","h2",
                "examLabelMode","GOETHE","date","time","city",".city","complete","#schedule"),"dd.MM.uuuu",null);
        var plan = sources.create(new Create(scope.id(),url,new Draft("Test",null,null,null,settings)),actor);
        var draft = sources.review(plan.id(),new Review(plan.version(),true,true,true,true,
                "test","fixture",1,null),actor);
        respond("""
                <main id="schedule"><article data-country="DE">
                  <h2>Goethe-Zertifikat B1</h2><time>04.05.2031</time><span class="city">Test city</span>
                </article></main>
                """);
        service.request(draft.id(),draft.version(),Purpose.ONLINE_TEST,actor);
        assertThat(worker.runOne(processor)).isTrue();
        var task = service.state(draft.id()).recent().getFirst();
        assertThat(task.status()).isEqualTo("FAILED");
        assertThat(task.reason()).isEqualTo("UNRESOLVED_LOCATION");
        assertThat(sources.get(draft.id()).live()).isNull();
        assertThat(samples.available()).isEmpty();
    }

    @Test
    void onlyTheUnambiguousLevelReachesThePublicScheduleAfterApproval() {
        var settings = new Settings(url,"DE",Format.HTML,Map.of(
                "rows","article","country","::attr(data-country)","examName","h2",
                "examLabelMode","GOETHE","date","time","level",".level",
                "cityOmitted",".national","complete","#schedule"),"dd.MM.uuuu",null);
        var plan = sources.create(new Create(scope.id(),url,new Draft("Test",null,null,null,settings)),actor);
        var draft = sources.review(plan.id(),new Review(plan.version(),true,true,true,true,
                "test","fixture",1,null),actor);
        respond("""
                <main id="schedule">
                  <article data-country="FR"><h2>Unrelated</h2></article>
                  <article data-country="DE" class="national">
                    <h2>Goethe-Zertifikat B1</h2><time>04.05.2028</time>
                  </article>
                  <article data-country="DE" class="national">
                    <h2>Goethe-Zertifikat B2</h2><span class="level">C1</span><time>05.05.2028</time>
                  </article>
                </main>
                """);
        service.request(draft.id(),draft.version(),Purpose.ONLINE_TEST,actor);
        assertThat(worker.runOne(processor)).isTrue();
        var live = enable(draft);
        assertThat(worker.runOne(processor)).isTrue();
        var report = sources.evidence(live.id(),live.version());
        assertThat(report.examples()).isEmpty();
        assertThat(report.firstReview().validRows()).isOne();
        assertThat(report.firstReview().issueRows()).isOne();
        var task = reviews.preview(report.firstReview().taskId()).task();
        reviews.decide(task.id(),new Decision(task.version(),task.businessVersion(),Action.APPROVE,
                "Europe/Berlin",null,null),actor);
        assertThat(sql.queryForList("SELECT level_name FROM visible_exam WHERE type_id=?",String.class,scope.typeId()))
                .containsExactly("B1");
        assertThat(sources.evidence(live.id(),live.version()).examples()).hasSize(1);
        assertThat(http.calls).hasValue(1);
    }
}
