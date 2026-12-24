package com.examtracker;

import com.examtracker.rezeption.IntentModel;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.*;
import static com.examtracker.rezeption.IntentModel.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "EXAMTRACKER_TEST_DB", matches = "true")
@Transactional
class TurnTest extends SessionFixture {
    static final String URL = "/api/v1/public/ai-rezeption/turns";
    @MockitoBean IntentModel model;
    @Autowired ObjectMapper json;
    MockMvc mvc;

    @BeforeEach
    void setup(@Autowired WebApplicationContext app) {
        mvc = MockMvcBuilders.webAppContextSetup(app).apply(springSecurity()).build();
    }

    JsonNode turn(Intent intent, JsonNode previous) throws Exception {
        when(model.extract(any(Turn.class))).thenReturn(intent);
        var body = json.createObjectNode().put("message","test").put("timeZone","Asia/Shanghai").put("uiLocale","en");
        if (previous != null) body.set("context",previous.get("context"));
        var result = mvc.perform(post(URL).with(csrf()).contentType("application/json").content(json.writeValueAsBytes(body)))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsByteArray());
    }

    @Test
    void anonymousPostStillRequiresCsrfAndValidInput() throws Exception {
        mvc.perform(post(URL).contentType("application/json").content("{}")).andExpect(status().isForbidden());
        mvc.perform(post(URL).with(csrf()).contentType("application/json").content("{}")).andExpect(status().isBadRequest());
        mvc.perform(post(URL).with(csrf()).contentType("application/json").content("{")).andExpect(status().isBadRequest());
        verifyNoInteractions(model);
    }

    @Test
    void calendarAnswersWithoutAnyModelCall() throws Exception {
        var result = mvc.perform(post(URL).with(csrf()).contentType("application/json").content("""
                {"message":"今年是那一年","timeZone":"Asia/Shanghai","uiLocale":"zh-CN"}
                """)).andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("CHAT")).andReturn();
        assertThat(json.readTree(result.getResponse().getContentAsByteArray()).path("message").asString())
                .matches("今年是 [0-9]{4} 年。");
        verifyNoInteractions(model);
    }

    @Test
    void samePublicCardsAndMatchedRegistrationWindow() throws Exception {
        var opening = day.minusDays(8);
        service.save(null,schedule(city,center,null,day,null,source,slot("match",opening,false)),actor);
        var reply = turn(new Intent(Action.EXAMS,"IELTS Academic","","","柏林","",
                DateKind.REGISTRATION,opening.toString(),"zh-CN"),null);
        assertThat(reply.path("kind").asString()).isEqualTo("EXAMS");
        var reference = mvc.perform(get("/api/v1/public/exams").param("typeIds",""+type).param("countryIds",""+country)
                .param("cityIds",""+city).param("size","10").param("registrationFrom",opening.toString())
                .param("registrationTo",opening.toString())).andExpect(status().isOk()).andReturn();
        var expected = json.readTree(reference.getResponse().getContentAsByteArray());
        for (var field : new String[]{"items","total","size","page"}) assertThat(reply.get(field)).isEqualTo(expected.get(field));
        var centers = turn(new Intent(Action.CENTERS,"","","","","",DateKind.KEEP,"","en"),reply);
        assertThat(centers.at("/items/0/evidence/sessionId").isNumber()).isTrue();
        assertThat(centers.at("/items/0/cityName").asString()).isEqualTo("Berlin");
        var reset = turn(new Intent(Action.RESET,"","","","","",DateKind.KEEP,"",""),centers);
        assertThat(reset.get("context").isNull()).isTrue();
    }

    @Test
    void clarificationRetainsPlaceAndPeriod() throws Exception {
        var reply = turn(new Intent(Action.EXAMS,"Goethe","","DE","","",DateKind.AMBIGUOUS,"NEXT_MONTH","en"),null);
        assertThat(reply.path("field").asString()).isEqualTo("LEVEL");
        var next = turn(new Intent(Action.FOLLOW,"","B1","","","",DateKind.KEEP,"",""),reply);
        assertThat(next.path("field").asString()).isEqualTo("DATE");
        var empty = turn(new Intent(Action.FOLLOW,"","","","","",DateKind.EXAM,"",""),next);
        assertThat(empty.path("kind").asString()).isEqualTo("EMPTY");
        assertThat(empty.at("/query/countryIds/0").asLong()).isEqualTo(country);
        assertThat(empty.at("/query/examFrom").isString()).isTrue();
        assertThat(empty.at("/query/registrationFrom").isNull()).isTrue();
    }

    @Test
    void rejectsForgedScopeAndKeepsOutOfScopeSeparate() throws Exception {
        var previous = turn(new Intent(Action.EXAMS,"Goethe","","DE","","",DateKind.KEEP,"","en"),null);
        var outside = turn(new Intent(Action.OUT_OF_SCOPE,"","","","","",DateKind.KEEP,"","en"),previous);
        assertThat(outside.get("context")).isEqualTo(previous.get("context"));
        var body = json.createObjectNode().put("message","B1").put("timeZone","UTC").put("uiLocale","en");
        body.set("context",previous.get("context"));
        var invalid = json.writeValueAsString(body).replace("CURRENT","HISTORY");
        mvc.perform(post(URL).with(csrf()).contentType("application/json").content(invalid))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void errorsExposeOnlyCodeAndRequestId() throws Exception {
        when(model.extract(any(Turn.class))).thenThrow(new Failure(504,"AI_TIMEOUT"));
        mvc.perform(post(URL).with(csrf()).contentType("application/json").content("""
            {"message":"private test question","timeZone":"UTC","uiLocale":"en"}
            """)).andExpect(status().isGatewayTimeout()).andExpect(jsonPath("$.code").value("AI_TIMEOUT"))
            .andExpect(jsonPath("$.requestId").isString()).andExpect(jsonPath("$.message").doesNotExist());
    }
}
