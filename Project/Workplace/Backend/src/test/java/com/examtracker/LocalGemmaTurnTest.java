package com.examtracker;

import com.examtracker.exam.session.SessionData.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.List;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.YearMonth;
import java.time.ZoneId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Opt in only with a dedicated test database and a locally installed Ollama model.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "EXAMTRACKER_TEST_DB", matches = "true")
@EnabledIfEnvironmentVariable(named = "EXAMTRACKER_TEST_OLLAMA", matches = "true")
@Transactional
class LocalGemmaTurnTest extends SessionFixture {
    @Autowired WebApplicationContext app;
    @Autowired ObjectMapper json;
    @Autowired Clock clock;

    @BeforeEach
    void addB1Session() {
        var active = catalog.active();
        var goethe = active.types().stream().filter(t -> t.name().equals("Goethe-Zertifikat")).findFirst().orElseThrow();
        var b1 = active.levels().stream().filter(l -> l.name().equals("B1")).findFirst().orElseThrow();
        var month = YearMonth.now(clock.withZone(ZoneId.of("Asia/Shanghai"))).plusMonths(1);
        service.save(null,new Input(goethe.id(),b1.id(),country,city,center,null,month.atDay(20),null,
                "Europe/Berlin",Status.SCHEDULED,true,List.of(source),List.of(slot("opening",month.atDay(2),false)),null),actor);
    }

    private JsonNode ask(String message, JsonNode previous) throws Exception {
        return ask(message,previous,null);
    }

    private JsonNode ask(String message, JsonNode previous, String previousQuestion) throws Exception {
        var body = json.createObjectNode().put("message",message).put("timeZone","Asia/Shanghai").put("uiLocale","zh-CN");
        if (previous != null) body.set("context",previous.get("context"));
        if (previousQuestion != null)
            body.putObject("previousChat").put("question",previousQuestion).put("answer",previous.path("message").asString());
        var mvc = MockMvcBuilders.webAppContextSetup(app).apply(springSecurity()).build();
        var result = mvc.perform(post(TurnTest.URL).with(csrf()).contentType("application/json")
                .content(json.writeValueAsBytes(body))).andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsByteArray());
    }

    @Test
    void levelKeepsCountryWithoutInventingDates() throws Exception {
        var first = ask("德国的 Goethe",null);
        assertThat(first.path("field").asString()).isEqualTo("LEVEL");
        assertThat(first.at("/context/query/countryIds/0").asLong()).isEqualTo(country);
        var next = ask("B1",first);
        assertThat(next.path("kind").asString()).isEqualTo("EXAMS");
        assertThat(next.at("/query/countryIds/0").asLong()).isEqualTo(country);
        assertThat(next.at("/query/levelIds/0").asLong()).isPositive();
        assertThat(next.at("/query/examFrom").isNull()).isTrue();
        assertThat(next.at("/query/registrationFrom").isNull()).isTrue();
    }

    @Test
    void chatPreservesLevelPromptAndResumesSearch() throws Exception {
        var first = ask("德国的 Goethe",null);
        var joke = ask("讲个笑话吧",first);
        assertThat(joke.path("kind").asString()).isEqualTo("CHAT");
        assertThat(joke.path("message").asString()).isNotBlank().doesNotStartWith("{");
        var more = ask("再讲一个",joke,"讲个笑话吧");
        assertThat(more.path("kind").asString()).isEqualTo("CHAT");
        assertThat(more.get("context")).isEqualTo(first.get("context"));
        assertThat(ask("B1",more,"再讲一个").path("kind").asString()).isEqualTo("EXAMS");
    }

    @Test
    void generalQuestionsDontLoseTheExamSearch() throws Exception {
        var first = ask("德国的 Goethe",null);
        var year = ask("今年是那一年",first);
        assertThat(year.path("kind").asString()).isEqualTo("CHAT");
        assertThat(year.path("message").asString()).contains(String.valueOf(YearMonth.now(clock.withZone(ZoneId.of("Asia/Shanghai"))).getYear()));
        assertThat(year.get("context")).isEqualTo(first.get("context"));
        var general = ask("为什么海水是咸的？",year,"今年是那一年");
        assertThat(general.path("kind").asString()).isEqualTo("CHAT");
        assertThat(general.path("message").asString()).containsAnyOf("盐","矿物","离子");
        assertThat(ask("B1",general,"为什么海水是咸的？").path("kind").asString()).isEqualTo("EXAMS");
        assertThat(ask("What is the capital of Italy?",null).path("kind").asString()).isEqualTo("CHAT");
    }

    @Test
    void separatesDatesAndResolvesAmbiguousSchedule() throws Exception {
        var month = YearMonth.now(clock.withZone(ZoneId.of("Asia/Shanghai"))).plusMonths(1);
        var exam = ask("德国下个月 Goethe B1 考试日期",null);
        assertThat(exam.path("kind").asString()).isEqualTo("EXAMS");
        assertThat(exam.at("/query/examFrom").asString()).isEqualTo(month.atDay(1).toString());
        assertThat(exam.at("/query/examTo").asString()).isEqualTo(month.atEndOfMonth().toString());
        assertThat(exam.at("/query/registrationFrom").isNull()).isTrue();
        var registration = ask("德国 Goethe B1 下个月何时报名",null);
        assertThat(registration.path("kind").asString()).isEqualTo("EXAMS");
        assertThat(registration.at("/query/registrationFrom").asString()).isEqualTo(month.atDay(1).toString());
        assertThat(registration.at("/query/examFrom").isNull()).isTrue();
        var unclear = ask("德国 Goethe B1 下个月的安排",null);
        assertThat(unclear.path("field").asString()).isEqualTo("DATE");
        var confirmed = ask("考试日期",unclear);
        assertThat(confirmed.get("query")).isEqualTo(exam.get("query"));
    }
}
