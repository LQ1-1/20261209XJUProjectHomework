package com.examtracker.rezeption;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import java.net.*;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static com.examtracker.rezeption.IntentModel.*;

class LocalIntentModelTest {
    @Test
    void structuredResponseAndTransportErrors() throws Exception {
        var json = JsonMapper.builder().build();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        var model = new LocalIntentModel(json,endpoint,"test",2000);
        var expected = new Intent(Action.EXAMS,"Goethe","B1","DE","","",DateKind.EXAM,"TODAY","en");
        server.createContext("/", exchange -> {
            try (exchange) {
                var body = json.readTree(exchange.getRequestBody());
                var text = body.at("/messages/1/content").asString();
                if (text.equals("busy")) { exchange.sendResponseHeaders(429,-1); return; }
                if (text.equals("slow")) {
                    try { Thread.sleep(300); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                }
                if (!body.at("/response_format/json_schema/schema/properties/action/enum").isArray()) {
                    exchange.sendResponseHeaders(400,-1);
                    return;
                }
                var content = text.equals("bad") ? "{}" : json.writeValueAsString(expected);
                var bytes = json.writeValueAsBytes(Map.of("choices",new Object[]{Map.of("message",Map.of("content",content))}));
                exchange.sendResponseHeaders(200,bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            assertThat(model.extract("Goethe B1","")).isEqualTo(expected);
            assertThatThrownBy(() -> model.extract("bad","")).hasMessage("AI_OUTPUT_INVALID");
            assertThatThrownBy(() -> model.extract("busy","")).hasMessage("AI_BUSY");
            assertThatThrownBy(() -> new LocalIntentModel(json,endpoint,"test",50).extract("slow","")).hasMessage("AI_TIMEOUT");
        } finally { server.stop(0); }
        assertThatThrownBy(() -> model.extract("offline","")).hasMessage("AI_UNAVAILABLE");
    }
}
