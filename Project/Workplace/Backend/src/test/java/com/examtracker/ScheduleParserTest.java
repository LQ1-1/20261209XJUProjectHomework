package com.examtracker;

import com.examtracker.admin.AdminService;
import com.examtracker.datasource.SourceService;
import com.examtracker.parser.ScheduleParser;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.*;
import java.util.*;

import static com.examtracker.datasource.SourceData.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "examtracker.collection.enabled=false")
@EnabledIfEnvironmentVariable(named = "EXAMTRACKER_TEST_DB", matches = "true")
@Transactional
class ScheduleParserTest extends SessionFixture {
    @Autowired ScheduleParser parser;
    @Autowired AdminService admins;
    @Autowired SourceService sources;
    @Autowired WebApplicationContext context;

    private final Settings html = new Settings(source,"DE",Format.HTML,Map.ofEntries(
            Map.entry("rows",".exam"),Map.entry("country","::attr(data-country)"),
            Map.entry("examName","h3"),Map.entry("city",".city"),Map.entry("center",".venue"),
            Map.entry("date","time::attr(datetime)"),Map.entry("dateEnd",".end"),
            Map.entry("windows",".window"),Map.entry("slotKey","::attr(data-id)"),Map.entry("label","b"),
            Map.entry("startDate",".start"),Map.entry("startTime",".at"),Map.entry("timezone",".zone"),
            Map.entry("method",".method"),Map.entry("address","a::attr(href)"),
            Map.entry("complete","#complete"),Map.entry("next","a.next"),Map.entry("empty",".empty")
    ),"yyyy-MM-dd","Asia/Shanghai");

    private static final String PAGE = """
        <main id=complete>
          <div class=exam data-country=FR><span>Not a target</span></div>
          <div class=exam data-country=DE><h3>Other test</h3></div>
          <div class=exam data-country=DE><h3>IELTS Academic</h3>
            <span class=city>Berlin alias</span><span class=venue>Test</span>
            <time datetime="2028-02-29"></time><span class=end>2028-03-02</span>
            <div class=window data-id=public><b>Public</b><span class=start>2028-02-10</span>
              <span class=method>ONLINE</span><a href="/register">Register</a></div>
            <div class=window data-id=members><b>Members</b><span class=start>2028-02-01</span>
              <span class=at>09:05</span><span class=zone>Europe/Berlin</span></div>
          </div>
        </main>
        """;

    @BeforeEach
    void addAlias() { geo.addAlias(city,"Berlin alias",actor); }

    @Test
    void groupedHtmlKeepsDatesUnderTheirOwnHeadingAndRejectsNestedGroups() {
        var settings = new Settings(source,"DE",Format.ADAPTER,Map.of(
                "adapterFormat","HTML","groups","section","rows","time","country","group:::attr(data-country)",
                "examName","group:h3","date","::attr(datetime)","city","group:.city","total","#count"),"uuuu-MM-dd",null);
        var input = """
                <span id=count>3</span>
                <section data-country=DE><h3>IELTS Academic</h3><b class=city>Berlin alias</b>
                  <time datetime=2028-05-21></time><time datetime=2028-05-22></time></section>
                <section data-country=DE><h3>IELTS General Training</h3><time datetime=2028-05-23></time></section>
                """;
        var batch = parser.parse(country,type,settings,input.getBytes(UTF_8));
        assertThat(batch.validCount()).isEqualTo(2);
        assertThat(batch.rows()).allSatisfy(row -> assertThat(row.cityId()).isEqualTo(city));
        var nested = input.replace("</section>","") + "</section></section>";
        assertThat(parser.parse(country,type,settings,nested.getBytes(UTF_8)).complete()).isFalse();
    }

    @Test
    void onlyMappedTargetFieldsAndAllRegistrationWindowsArePreserved() {
        var batch = parser.parse(country,type,html,PAGE.getBytes(UTF_8));
        assertThat(batch.failure()).isNull();
        assertThat(batch.rows()).hasSize(1);
        var entry = batch.rows().getFirst();
        assertThat(entry.issues()).isEmpty();
        assertThat(entry.cityId()).isEqualTo(city);
        assertThat(entry.centerId()).isEqualTo(center);
        assertThat(entry.examDateStart()).isEqualTo(LocalDate.of(2028,2,29));
        assertThat(entry.examDateEnd()).isEqualTo(LocalDate.of(2028,3,2));
        assertThat(entry.windows()).hasSize(2);
        assertThat(entry.windows().getFirst().address()).isEqualTo("https://example.org/register");
        assertThat(entry.windows().getFirst().startTime()).isNull();
        assertThat(entry.windows().getFirst().timezone()).isEqualTo("Asia/Shanghai");
        assertThat(entry.windows().getLast().startTime()).isEqualTo(LocalTime.of(9,5));
        assertThat(entry.windows().getLast().timezone()).isEqualTo("Europe/Berlin");
    }

    @Test
    void unknownCitiesAndUnconfirmedLinksRequireReviewWithoutNewDirectoryRows() {
        String page = PAGE.replace("Berlin alias","Unknown").replace("/register","https://unverified.example.org/form");
        var entry = parser.parse(country,type,html,page.getBytes(UTF_8)).rows().getFirst();
        assertThat(entry.issues()).contains("UNKNOWN_CITY","NEW_REGISTRATION_HOST");
        assertThat(entry.cityId()).isNull();
        assertThat(geo.cities(country,"Unknown",false)).isEmpty();
    }

    @Test
    void rejectImpossibleDatesChallengesAndUnprovenEmptyResults() {
        for (String page : List.of(PAGE.replace("2028-02-29","2027-02-29"),
                PAGE+"<a class=next>next</a>",PAGE.replace("id=complete",""),
                PAGE+"<input type=password>",PAGE+"<div id=captcha></div>","<main id=complete></main>")) {
            assertThat(parser.parse(country,type,html,page.getBytes(UTF_8)).outcome()).isEqualTo(Outcome.FAILED);
        }
        assertThat(parser.parse(country,type,html,"<main id=complete class=empty></main>".getBytes(UTF_8))
                .outcome()).isEqualTo(Outcome.CONFIRMED_EMPTY);
    }

    @Test
    void jsonPathsDoNotCrossScopesAndUnrecognizedCountryIsNotAnEmptyResult() {
        var config = new Settings(source,"DE",Format.JSON,Map.of("rows","/payload/items","country","locale.code",
                "examName","name","date","day","total","total","cityOmitted","national"),"uuuu-MM-dd",null);
        var page = """
            {"total":1,"payload":{"items":[{"locale":{"code":"DE"},"name":"IELTS Academic",
            "day":"2027-01-01","national":true}]}}
            """;
        var result = parser.parse(country,type,config,page.getBytes(UTF_8));
        assertThat(result.validCount()).isOne();
        assertThat(result.rows().getFirst().cityId()).isNull();
        assertThat(parser.parse(country,type,config,page.replace("DE","FR").getBytes(UTF_8)).outcome())
                .isEqualTo(Outcome.CONFIRMED_EMPTY);
        for (String broken : List.of(page.replace("DE","?"),page.replace("code","unknown"),page+"{}",
                page.replace("\"total\":1","\"total\":1,\"total\":0"),page.substring(0,30))) {
            assertThat(parser.parse(country,type,config,broken.getBytes(UTF_8)).outcome()).isEqualTo(Outcome.FAILED);
        }
    }

    @Test
    void brandedLabelsAreOptInAndNeverTreatUnrecognizedVariantsAsEmpty() {
        var rules = new HashMap<>(html.rules());
        rules.put("examLabelMode", "IELTS");
        var settings = new Settings(source,"DE",Format.HTML,rules,html.datePattern(),null);
        String page = PAGE.replace("Other test", "General Training").replace("IELTS Academic","Academic");
        var result = parser.parse(country,type,settings,page.getBytes(UTF_8));
        assertThat(result.validCount()).isOne();
        assertThat(result.rows().getFirst().examName()).isEqualTo("IELTS Academic");
        assertThat(parser.parse(country,type,settings,page.replace("Academic","Academic for UKVI").getBytes(UTF_8))
                .failure()).isEqualTo("UNKNOWN_EXAM_LABEL");
        assertThat(parser.parse(country,type,html,page.getBytes(UTF_8)).rows()).isEmpty();
    }

    @Test
    void goetheLevelMustBeExplicitAndAgreeWithAnySeparateField() {
        long goethe = catalog.list(true).types().stream().filter(t -> t.name().equals("Goethe-Zertifikat"))
                .findFirst().orElseThrow().id();
        var settings = new Settings(source,"DE",Format.JSON,Map.of("rows","items","total","count",
                "country","country","examName","title","examLabelMode","GOETHE","level","level",
                "date","date","city","city"),"uuuu-MM-dd",null);
        String page = """
                {"count":1,"items":[{"country":"DE","title":"Goethe-Zertifikat B1",
                "level":"B1","date":"2028-05-01","city":"Berlin"}]}
                """;
        var entry = parser.parse(country,goethe,settings,page.getBytes(UTF_8)).rows().getFirst();
        assertThat(entry.valid()).isTrue();
        assertThat(entry.levelName()).isEqualTo("B1");
        assertThat(entry.levelId()).isNotNull();
        assertThat(parser.parse(country,type,settings,page.getBytes(UTF_8)).failure()).isEqualTo("LABEL_SCOPE_MISMATCH");
        assertThat(parser.parse(country,goethe,settings,page.replace("Zertifikat B1","Zertifikat B2")
                .getBytes(UTF_8)).rows().getFirst().issues()).contains("CONFLICTING_LEVEL");
        assertThat(parser.parse(country,goethe,settings,page.replace("B1","B1/B2").getBytes(UTF_8))
                .outcome()).isEqualTo(Outcome.FAILED);
    }

    @Test
    void manualSampleIsPrivateReparsableAndNeverCertifiesADraft() throws Exception {
        var scope = sources.saveScope(new ScopeInput(country,type,7,true,null),actor);
        var p = sources.create(new Create(scope.id(),source,new Draft("Sample",null,null,null,html)),actor);
        String path = "/api/v1/admin/sources/" + p.id() + "/sample";
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String temporary = UUID.randomUUID().toString();
        var user = admins.create(actor,"sample_editor",temporary);
        String password = UUID.randomUUID().toString();
        admins.change(user.id(),user.version(),temporary,password);
        var session = (MockHttpSession) mvc.perform(post("/api/v1/auth/login").with(csrf())
                .param("username",user.username()).param("password",password))
                .andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
        mvc.perform(post(path).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post(path).session(session)).andExpect(status().isForbidden());
        mvc.perform(post(path).param("version","0").session(session).with(csrf())
                .contentType("application/octet-stream").content(PAGE.getBytes(UTF_8)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(1))
                .andExpect(jsonPath("$.rows[0].windows.length()").value(2));
        mvc.perform(post(path+"/reparse").param("version","0").session(session).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
        mvc.perform(delete(path).session(session).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(post(path+"/reparse").param("version","0").session(session).with(csrf()))
                .andExpect(status().isNotFound());
        assertThat(sources.get(p.id()).draft().onlineTest()).isNull();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM collection_batch",Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM exam_session",Integer.class)).isZero();
    }
}
