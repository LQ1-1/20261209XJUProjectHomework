package com.examtracker.rezeption;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import static org.assertj.core.api.Assertions.*;
import static com.examtracker.rezeption.IntentModel.*;

class LocalIntentModelTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private final ConcurrentLinkedQueue<JsonNode> requests = new ConcurrentLinkedQueue<>();
    private final Intent expected = new Intent(Action.EXAMS,"Goethe","B1","DE","","",DateKind.EXAM,"","en");
    private HttpServer server;
    private String baseUrl;
    private LocalIntentModel model;

    private static Turn turn(String message, String pending) {
        return new Turn(message,pending,"zh-CN",null,!pending.isEmpty(),java.time.ZonedDateTime.now(),System.nanoTime());
    }

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        server.createContext("/api/chat", exchange -> {
            try (exchange) {
                var body = json.readTree(exchange.getRequestBody());
                requests.add(body);
                var text = body.at("/messages/1/content").asString();
                if (text.matches("429|504|404|500")) {
                    exchange.sendResponseHeaders(Integer.parseInt(text),-1);
                    return;
                }
                if (text.equals("slow")) {
                    try { Thread.sleep(450); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                }
                var content = switch (text) {
                    case "language" -> json.writeValueAsString(expected).replace("\"en\"","\"de\"");
                    case "德国的 Goethe","今天考试" -> json.writeValueAsString(expected).replace("\"period\":\"\"","\"period\":\"TODAY\"");
                    case "下个月的安排" -> json.writeValueAsString(expected).replace("\"period\":\"\"","\"period\":\"NEXT_MONTH\"");
                    case "bad" -> "{}";
                    case "wrong" -> json.writeValueAsString(expected).replace("EXAMS","UNKNOWN");
                    case "null" -> json.writeValueAsString(expected).replace("\"B1\"","null");
                    default -> json.writeValueAsString(expected);
                };
                var bytes = json.writeValueAsBytes(Map.of("model","gemma4-local","done",true,
                        "created_at","2026-01-01T00:00:00Z","done_reason","stop",
                        "message",Map.of("role","assistant","content",content)));
                exchange.getResponseHeaders().set("Content-Type","application/json");
                exchange.sendResponseHeaders(200,bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        model = new LocalIntentModel(json,baseUrl,"gemma4-local",3000);
    }

    @AfterEach
    void stop() { server.stop(0); }

    @Test
    void sendsLiteralMessagesWithOllamaSchemaAndNoThinking() {
        assertThat(model.extract(turn("Goethe {B1}","LEVEL"))).isEqualTo(expected);
        var request = requests.element();
        assertThat(request.path("model").asString()).isEqualTo("gemma4-local");
        assertThat(request.at("/messages/0/content").asString()).contains("Pending field: LEVEL","{\"action\":");
        assertThat(request.at("/messages/1/content").asString()).isEqualTo("Goethe {B1}");
        assertThat(request.at("/format/properties/action/enum").isArray()).isTrue();
        assertThat(request.at("/format/properties/language/enum")).isEqualTo(json.valueToTree(java.util.List.of("","zh-CN","en")));
        assertThat(request.at("/format/required").size()).isEqualTo(9);
        assertThat(request.at("/format/additionalProperties").asBoolean()).isFalse();
        assertThat(request.path("think").asBoolean()).isFalse();
        assertThat(request.path("stream").asBoolean()).isFalse();
        assertThat(request.at("/options/num_predict").asInt()).isEqualTo(256);
        assertThat(request.at("/options/temperature").asDouble()).isZero();
    }

    @Test
    void explicitChoicesOnlySupplyThePendingField() {
        assertThat(model.extract(turn("b1","LEVEL"))).isEqualTo(new Intent(Action.FOLLOW,"","B1","","","",DateKind.KEEP,"",""));
        assertThat(model.extract(turn("考试日期","DATE")).dateKind()).isEqualTo(DateKind.EXAM);
        assertThat(model.extract(turn("Registration opening dates","DATE")).dateKind()).isEqualTo(DateKind.REGISTRATION);
        assertThat(model.extract(turn("都可以","LEVEL")).level()).isEmpty();
        assertThat(requests).isEmpty();
        model.extract(turn("B1 下周考试","LEVEL"));
        assertThat(requests).hasSize(1);
    }

    @Test
    void explicitDatesAndGoalsRefineValidModelOutput() {
        assertThat(model.extract(turn("德国的 Goethe","")).period()).isEmpty();
        assertThat(model.extract(turn("今天考试","")).period()).isEqualTo("TODAY");
        assertThat(model.extract(turn("下个月何时报名","")).dateKind()).isEqualTo(DateKind.REGISTRATION);
        assertThat(model.extract(turn("下个月的安排","")).dateKind()).isEqualTo(DateKind.AMBIGUOUS);
        assertThat(model.extract(turn("考试日期和报名开始日期","")).dateKind()).isEqualTo(DateKind.AMBIGUOUS);
        assertThat(model.extract(turn("德国的考点","")).action()).isEqualTo(Action.CENTERS);
        assertThat(model.extract(turn("柏林 Goethe B1 通过率","")).action()).isEqualTo(Action.OUT_OF_SCOPE);
        var bare = model.extract(turn("Goethe B1",""));
        assertThat(bare.country()).isEmpty();
        assertThat(bare.period()).isEmpty();
    }

    @Test
    void chatUsesPlainTextWithOnlyThePreviousExchange() {
        model.chat(new Turn("再讲一个","","zh-CN",new Exchange("讲个笑话","前一个笑话"),
                false,java.time.ZonedDateTime.now(),System.nanoTime()));
        var request = requests.element();
        assertThat(request.path("format").isMissingNode() || request.path("format").isNull()).isTrue();
        assertThat(request.path("messages").size()).isEqualTo(4);
        assertThat(request.at("/messages/2/role").asString()).isEqualTo("assistant");
        assertThat(request.at("/messages/3/content").asString()).isEqualTo("再讲一个");
        assertThat(request.path("think").asBoolean()).isFalse();
    }

    @Test
    void casualPhrasesDoNotOverrideExamQuestions() {
        for (var text : new String[]{"你好！","雅思是什么","Who is Goethe?","tell me a joke","谢谢","你喜欢什么电影？"})
            assertThat(SearchRouting.isSearch(turn(text,""))).isFalse();
        for (var text : new String[]{"你好，查一下 Goethe","B1","谢谢，考试日期","hi, any seats?","下周","报名开始日期"})
            assertThat(SearchRouting.isSearch(turn(text,"LEVEL"))).isTrue();
        assertThat(SearchRouting.isSearch(turn("再讲一个","LEVEL"))).isFalse();
    }

    @Test
    void classifierRejectsUnknownResultsAndHonorsTheOriginalDeadline() {
        assertThatThrownBy(() -> model.isChat(turn("bad",""))).hasMessage("AI_OUTPUT_INVALID");
        var expired = new Turn("why?","","en",null,false,java.time.ZonedDateTime.now(),
                System.nanoTime() - java.time.Duration.ofSeconds(10).toNanos());
        assertThatThrownBy(() -> model.chat(expired)).hasMessage("AI_TIMEOUT");
        assertThat(requests).hasSize(1);
    }

    @Test
    void rejectsMalformedIntents() {
        for (var text : new String[]{"bad","wrong","null","language"})
            assertThatThrownBy(() -> model.extract(turn(text,""))).hasMessage("AI_OUTPUT_INVALID");
    }

    @Test
    void mapsProviderErrorsWithoutRetryOrModelPull() {
        for (var text : new String[]{"429","504","404","500"}) {
            String code = switch (text) {
                case "429" -> "AI_BUSY";
                case "504" -> "AI_TIMEOUT";
                default -> "AI_UNAVAILABLE";
            };
            assertThatThrownBy(() -> model.extract(turn(text,""))).hasMessage(code);
        }
        assertThat(requests).hasSize(4);
    }

    @Test
    void enforcesDeadlineAndHandlesUnavailableServer() {
        var limited = new LocalIntentModel(json,baseUrl,"gemma4-local",100);
        assertThatThrownBy(() -> limited.extract(turn("slow",""))).hasMessage("AI_TIMEOUT");
        server.stop(0);
        assertThatThrownBy(() -> model.extract(turn("offline",""))).hasMessage("AI_UNAVAILABLE");
    }
}
