package com.examtracker;

import com.examtracker.exam.session.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "EXAMTRACKER_TEST_DB", matches = "true")
@Transactional
class CenterProofTest extends SessionFixture {
    @Autowired org.apache.ibatis.session.SqlSession sql;
    @Test
    void distinguishesRangeCancellationAndAssociation(@Autowired PublicSchedule schedule) {
        var query = new Search(null,null,List.of(type),null,List.of(country),null,null,null,
                day,day,null,null,null,null,1,10);
        assertThat(schedule.centers(query)).isEmpty();
        service.save(null, schedule(city,center,null,day.plusDays(1),null,source), actor);
        assertThat(schedule.centers(query).getFirst().sessionAvailability()).isEqualTo("NO_SESSIONS_IN_RANGE");
        service.save(null, schedule(city,center,null,day,null,source), actor);
        assertThat(schedule.centers(query)).singleElement().extracting(PublicSchedule.Site::sessionAvailability)
                .isEqualTo("HAS_MATCHING_SESSIONS");
        db.update("UPDATE exam_session SET status='CANCELLED' WHERE center_id=?",center);
        sql.clearCache();
        assertThat(schedule.centers(query)).isEmpty();
        db.update("INSERT INTO center_exam_association(center_id,type_id,source_url,verified_at,enabled) VALUES(?,?,?,NOW(),true)",
                center,type,source);
        sql.clearCache();
        assertThat(schedule.centers(query).getFirst().sessionAvailability()).isEqualTo("NO_CURRENT_SESSIONS");
        db.update("UPDATE center_exam_association SET enabled=false WHERE center_id=?",center);
        sql.clearCache();
        assertThat(schedule.centers(query)).isEmpty();
    }
}
