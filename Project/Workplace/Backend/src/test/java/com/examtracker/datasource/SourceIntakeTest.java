package com.examtracker.datasource;

import com.examtracker.admin.AdminMapper;
import com.examtracker.common.SupportedScope;
import com.examtracker.security.AdminPrincipal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.*;

@Transactional
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "examtracker.collection.enabled=false")
@EnabledIfEnvironmentVariable(named = "EXAMTRACKER_TEST_DB", matches = "true")
class SourceIntakeTest {
    @Autowired SourceIntake intake;
    @Autowired SourceService plans;
    @Autowired AdminMapper accounts;
    @Autowired SupportedScope supported;
    @Autowired JdbcTemplate db;

    @Test void intakeAndRollout() {
        var actor = new AdminPrincipal(accounts.superAdmin());
        var url = new SourceIntake.Link("https://www.goethe.de/ins/sg/en/kur/prf/anm.html");
        var receipt = intake.submit(url, actor);
        assertThat(receipt.duplicate()).isFalse();
        assertThat(intake.submit(url, actor).duplicate()).isTrue();
        var entry = intake.list().stream().filter(i -> i.sourceId()==receipt.sourceId()).findFirst().orElseThrow();
        assertThat(entry.state()).isEqualTo("DRAFT");
        var plan = plans.get(entry.planId());
        assertThat(plan.enabled()).isFalse();
        assertThat(plan.draft().input().templateId()).isEqualTo("goethe.sg.dates");
        assertThat(plan.draftPermission()).isNull();
        var berlin = intake.submit(new SourceIntake.Link("https://www.goethe.de/ins/de/de/prf/ort/ber/gzb1.cfm"), actor);
        var item = intake.list().stream().filter(i -> i.sourceId()==berlin.sourceId()).findFirst().orElseThrow();
        var candidate = plans.get(item.planId());
        assertThat(candidate.draft().input().templateId()).isEqualTo("goethe.de.berlin.b1");
        assertThat(candidate.enabled()).isFalse();
        assertThat(candidate.draftPermission()).isNull();
        for (String path : java.util.List.of("de/de/prf/ort/ber/gzb2.cfm", "gb/en/m/spr/prf/gzb1.cfm",
                "us/en/spr/prf/gzb1.cfm", "kr/ko/spr/prf/gzb1.cfm", "jp/ja/spr/prf/gzb1.cfm",
                "ph/en/spr/prf/gzb1.cfm", "fr/fr/m/sta/par/prf/gzb1.cfm", "ca/en/sta/tor/prf/beratung-und-information.html")) {
            var pending = intake.submit(new SourceIntake.Link("https://www.goethe.de/ins/" + path), actor);
            assertThat(intake.list()).anyMatch(i -> i.sourceId()==pending.sourceId()
                    && i.planId()==null && i.state().equals("WAITING"));
        }
        long ielts = db.queryForObject("SELECT id FROM exam_type WHERE name='IELTS Academic'", Long.class);
        assertThat(supported.includes(plan.scope().countryId(), ielts)).isFalse();
        assertThat(supported.types()).containsExactly(plan.scope().typeId());
        long cn = db.queryForObject("SELECT id FROM country WHERE code='CN'", Long.class);
        assertThat(supported.includes(cn,plan.scope().typeId())).isFalse();
        assertThatThrownBy(() -> plans.saveScope(new SourceData.ScopeInput(cn,plan.scope().typeId(),7,false,null),actor.id()))
                .isInstanceOf(ResponseStatusException.class);
    }
}
