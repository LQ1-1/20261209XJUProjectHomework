package com.examtracker;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.ZoneId;
import static com.examtracker.exam.session.SessionData.*;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "EXAMTRACKER_TEST_DB", matches = "true")
@Transactional
class SessionWriteTest extends SessionFixture {
    @Test
    void knownCenterMergesSourcesAndWindowsButNeverConflictingDates() {
        var a = slot("a", day.minusDays(12), false);
        var first = service.save(null, schedule(city, center, null, day, day, source, a), actor);
        var extra = schedule(city, center, null, day, null, source + "2", slot("b", null, false));
        var merged = service.save(null, extra, actor);
        assertThat(merged.id()).isEqualTo(first.id());
        assertThat(merged.data().sourceUrls()).hasSize(2);
        assertThat(merged.data().windows()).hasSize(2).contains(a);
        assertThat(service.save(null, extra, actor).data().version()).isEqualTo(1);
        assertThat(service.history(first.id())).hasSize(2);
        assertThatThrownBy(() -> service.save(null, schedule(city, center, null, day, null, source,
                slot("a", day.minusDays(11), false)), actor)).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void unknownCenterRequiresReview() {
        var input = schedule(city, null, null, day, null, source);
        service.save(null, input, actor);
        assertThatThrownBy(() -> service.save(null, input, actor)).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void reschedulePreservesIdentityAndRetiresRemovedWindows() {
        var d = service.save(null, schedule(city, center, null, day, null, source, slot("a", null, false)), actor);
        var moved = service.save(d.id(), edit(d, day.plusDays(4), Status.RESCHEDULED), actor);
        assertThat(moved.id()).isEqualTo(d.id());
        assertThat(moved.archiveAt()).isEqualTo(day.plusDays(5).atStartOfDay(ZoneId.of("Europe/Berlin")).toInstant());
        assertThat(service.get(d.id()).data().windows()).isEmpty();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM registration_window WHERE deleted", Integer.class)).isOne();
        assertThat(service.history(d.id()).getLast().snapshot()).contains(day.toString());
        assertThatThrownBy(() -> service.save(d.id(), edit(d, day, Status.CANCELLED), actor))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void mismatchedLocationIsRejected() {
        assertThatThrownBy(() -> service.save(null, schedule(city, center + 100, null, day, null, source), actor))
                .isInstanceOf(ResponseStatusException.class);
    }
}
