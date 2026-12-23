package com.examtracker;

import com.examtracker.common.directory.Names;
import com.examtracker.datasource.SourceService;
import com.examtracker.geography.GeographyService.*;
import com.examtracker.parser.ScheduleParser;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

import static com.examtracker.datasource.SourceData.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties="examtracker.collection.enabled=false")
@EnabledIfEnvironmentVariable(named="EXAMTRACKER_TEST_DB",matches="true")
@Transactional
class SingaporeScheduleTest extends SessionFixture {
    @Autowired ScheduleParser parser;
    @Autowired SourceService sources;
    long sg, goethe;

    @BeforeEach
    void locations() {
        sg = db.queryForObject("SELECT id FROM country WHERE code='SG'",Long.class);
        goethe = db.queryForObject("SELECT id FROM exam_type WHERE name='Goethe-Zertifikat'",Long.class);
        var place = geo.saveCity(null,new CityInput(sg,new Names(null,"Singapore",null,null),
                "Asia/Singapore",true,null),actor);
        for (String name : List.of("Goethe-Institut Singapore","IELTS on Computer - IDP Education - One Raffles Place"))
            geo.saveCenter(null,new CenterInput(place.id(),name,null,"Asia/Singapore",true,null),actor);
    }

    @Test
    void selectingTemplateDoesNotAuthorizeOrEnableAnything() {
        assertThat(sources.available(country,goethe)).noneMatch(t -> t.id().equals("goethe.sg.dates"));
        var t = sources.available(sg,goethe).getFirst();
        var scope = sources.saveScope(new ScopeInput(sg,goethe,7,true,null),actor);
        var p = sources.create(new Create(scope.id(),t.defaults().requestUrl(),
                new Draft("Test",null,t.id(),t.version(),null)),actor);
        assertThat(p.enabled()).isFalse();
        assertThat(p.draftPermission()).isNull();
        assertThatThrownBy(() -> sources.onlineTest(p.id(),p.version())).isInstanceOf(ResponseStatusException.class);
        var custom = new Settings(source,null,null,null,null,null);
        assertThatThrownBy(() -> sources.edit(p.id(),new Edit(p.version(),
                new Draft("Override",null,t.id(),t.version(),custom)),actor)).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void onlyExamDatesAreReadWithinTheirOwnLevel() {
        var settings = sources.available(sg,goethe).getFirst().defaults();
        StringBuilder html = new StringBuilder("<p>All exams take place at Goethe-Institut Singapore. Please register online.</p><ul>");
        for (var level : List.of("A1","A2","B1","B2","C1","C2")) {
            html.append("<li><h3>Goethe-Zertifikat ").append(level)
                    .append(level.equals("C2") ? ": Großes Deutsches Sprachdiplom" : "").append("</h3>");
            html.append(level.equals("C2") ? "Dates on request <a>exams-singapore@goethe.de</a>" : "Dates (Register by)<br>12.06.2031 (01.05.2031)");
            if (level.equals("A1")) html.append("<p>Price</p><h3>A1 Fit in Deutsch</h3>Dates (Register by) 11.01.2031");
            html.append("<p>Price</p><a href='/registration'>Registration</a></li>");
        }
        var input = html.append("<li><h3>TestDaF</h3>15.07.2031</li></ul>").toString();
        var batch = parser.parse(sg,goethe,settings,input.getBytes(UTF_8));
        assertThat(batch.validCount()).isEqualTo(5);
        assertThat(batch.rows()).allSatisfy(row -> {
            assertThat(row.examDateStart()).hasToString("2031-06-12");
            assertThat(row.windows().getFirst().startDate()).isNull();
            var address = row.windows().getFirst().address();
            if (row.levelName().equals("A1")) assertThat(address).isNull();
            else assertThat(address).isEqualTo("https://www.goethe.de/registration");
        });
        assertThat(parser.parse(sg,goethe,settings,input.replace("B1","B2").getBytes(UTF_8)).complete()).isFalse();
        assertThat(parser.parse(sg,goethe,settings,input.replace("12.06.2031","TBA").getBytes(UTF_8)).complete()).isFalse();
    }

    @Test
    void idpRequiresExplicitYearAndCompleteInventoryAndSeparatesTypes() {
        var settings = sources.available(sg,type).getFirst().defaults();
        var page = """
            <h2>Showing 3 test sessions in Singapore</h2>
            <article><time datetime='2031-01-04'>4 Jan</time> IELTS Academic
              IELTS on Computer - IDP Education - One Raffles Place <a>Select and continue</a></article>
            <article><time datetime='2031-01-05'>5 Jan</time> IELTS General Training
              IELTS on Computer - IDP Education - One Raffles Place <a>Select and continue</a></article>
            <article><time datetime='2031-01-06'>6 Jan</time> IELTS for UKVI (Academic) <a>Select and continue</a></article>
            """;
        var batch = parser.parse(sg,type,settings,page.getBytes(UTF_8));
        assertThat(batch.validCount()).isOne();
        assertThat(batch.rows().getFirst().examDateStart()).hasToString("2031-01-04");
        for (var bad : List.of(page.replace("2031-",""),page.replace("Showing 3","Showing 10"),page.replace("time ","span ")))
            assertThat(parser.parse(sg,type,settings,bad.getBytes(UTF_8)).outcome()).isEqualTo(Outcome.FAILED);
    }
}
