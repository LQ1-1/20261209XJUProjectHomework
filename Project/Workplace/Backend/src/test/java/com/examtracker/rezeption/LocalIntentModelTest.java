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
    private final Intent expected = new Intent(Action.EXAMS,"Goethe","B1","DE","","",DateKind.EXAM,"TODAY","en");
    private HttpServer server;
    private String baseUrl;
    private LocalIntentModel model;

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
        assertThat(model.extract("Goethe {B1}","LEVEL")).isEqualTo(expected);
        var request = requests.element();
        assertThat(request.path("model").asString()).isEqualTo("gemma4-local");
        assertThat(request.at("/messages/0/content").asString()).contains("Pending field: LEVEL","{\"action\":");
        assertThat(request.at("/messages/1/content").asString()).isEqualTo("Goethe {B1}");
        assertThat(request.at("/format/properties/action/enum").isArray()).isTrue();
        assertThat(request.at("/format/required").size()).isEqualTo(9);
        assertThat(request.at("/format/additionalProperties").asBoolean()).isFalse();
        assertThat(request.path("think").asBoolean()).isFalse();
        assertThat(request.path("stream").asBoolean()).isFalse();
        assertThat(request.at("/options/num_predict").asInt()).isEqualTo(256);
        assertThat(request.at("/options/temperature").asDouble()).isZero();
    }

    @Test
    void rejectsMalformedIntents() {
        for (var text : new String[]{"bad","wrong","null"})
            assertThatThrownBy(() -> model.extract(text,"")).hasMessage("AI_OUTPUT_INVALID");
    }

    @Test
    void mapsProviderErrorsWithoutRetryOrModelPull() {
        for (var text : new String[]{"429","504","404","500"}) {
            String code = switch (text) {
                case "429" -> "AI_BUSY";
                case "504" -> "AI_TIMEOUT";
                default -> "AI_UNAVAILABLE";
            };
            assertThatThrownBy(() -> model.extract(text,"")).hasMessage(code);
        }
        assertThat(requests).hasSize(4);
    }

    @Test
    void enforcesDeadlineAndHandlesUnavailableServer() {
        var limited = new LocalIntentModel(json,baseUrl,"gemma4-local",100);
        assertThatThrownBy(() -> limited.extract("slow","")).hasMessage("AI_TIMEOUT");
        server.stop(0);
        assertThatThrownBy(() -> model.extract("offline","")).hasMessage("AI_UNAVAILABLE");
    }
}
