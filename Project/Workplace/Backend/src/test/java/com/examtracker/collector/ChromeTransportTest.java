package com.examtracker.collector;

import com.microsoft.playwright.*;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.net.ProtocolException;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static com.examtracker.collector.CollectionTransport.Mode.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ChromeTransportTest {
    private static final String UK = "https://www.goethe.de/ins/gb/en/m/spr/prf/gzb1.cfm";

    @Test void usesChromeForCertificatePagesAndCustomSources() throws Exception {
        var transport = new ChromeTransport(mock(DispatchMapper.class));
        assertThat(transport.mode()).isEqualTo(CHROME);
        for (var page : List.of(UK, "https://www.goethe.de/ins/de/de/prf/ort/ber/gzb1.cfm",
                "https://www.goethe.de/ins/sg/en/kur/prf/anm.html", "https://example.org/calendar?city=A%2FB&page=2",
                "http://schedule.example.org/dates.json"))
            assertThat(ChromeTransport.checkedTarget(page).normalized()).isEqualTo(page);
        assertThat(ChromeTransport.checkedTarget("HTTPS://Example.org:443/exams?type=成人&page=2").normalized())
                .isEqualTo("https://example.org/exams?type=%E6%88%90%E4%BA%BA&page=2");
    }

    @Test void unsafeDestinationsAreRejectedBeforeNavigation() throws Exception {
        var db = mock(DispatchMapper.class);
        var transport = new ChromeTransport(db);
        for (var page : List.of("file:///tmp/page.html","https://user@example.org/", "https://example.org:444/",
                "https://example.org/#x", "http://127.0.0.1/", "http://[::1]/", "http://test.localhost/",
                "http://localhost/", "http://a.example.org:443/", "https://example.org:80/", "relative/path")) {
            assertThatThrownBy(() -> transport.get(1L, page)).as(page).isInstanceOf(ProtocolException.class);
        }
        verifyNoInteractions(db);
        var publicIp = InetAddress.getByName("1.1.1.1");
        assertThat(ChromeTransport.publicAddress(new InetAddress[] {publicIp})).isEqualTo(publicIp);
        assertThatThrownBy(() -> ChromeTransport.publicAddress(new InetAddress[] {publicIp, InetAddress.getLoopbackAddress()}))
                .isInstanceOf(UnknownHostException.class);
    }

    @Test void cancelledJobsDoNotStartABrowser() {
        var db = mock(DispatchMapper.class);
        assertThatThrownBy(() -> new ChromeTransport(db).get(12, UK))
                .isInstanceOf(IOException.class).hasMessage("Cancelled");
        verify(db).remaining(12);
    }

    // Opt-in integration test. Only the stream reader is exercised against a loopback fixture.
    @Test
    @EnabledIfSystemProperty(named="collection.browser.test", matches="true")
    void chromeReadsOnlyOneDocumentAndDoesNotFollowRedirectsOrLoadScripts() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var calls = new AtomicInteger();
        var html = "<html>Prüfung 歌德 <script src='/extra'></script><img src='/extra'></html>".getBytes(UTF_8);
        var json = "{\"items\":[\"Prüfung\",\"考试\"],\"page\":2}".getBytes(UTF_8);
        var queries = new java.util.concurrent.ConcurrentLinkedQueue<String>();
        server.createContext("/", exchange -> {
            try (exchange) {
                calls.incrementAndGet();
                var path = exchange.getRequestURI().getPath();
                var headers = exchange.getResponseHeaders();
                if (exchange.getRequestURI().getRawQuery() != null) queries.add(exchange.getRequestURI().getRawQuery());
                headers.set("Content-Type", switch (path) {
                    case "/pdf" -> "application/pdf";
                    case "/json", "/download" -> "application/json; charset=utf-8";
                    case "/vendor" -> "application/vnd.schedule+json";
                    default -> "text/html; charset=UTF-8";
                });
                if (path.equals("/download")) headers.set("Content-Disposition", "attachment; filename=dates.json");
                headers.set("Set-Cookie", "test_session=test");
                int code = switch (path) {
                    case "/redirect" -> { headers.set("Location", "/extra"); yield 302; }
                    case "/busy" -> { headers.set("Retry-After", "3600"); yield 429; }
                    case "/denied" -> 403;
                    default -> 200;
                };
                byte[] body = switch (path) {
                    case "/large" -> new byte[CollectionTransport.LIMIT + 1];
                    case "/json", "/vendor", "/download" -> json;
                    default -> html;
                };
                exchange.sendResponseHeaders(code, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        try (var pw = Playwright.create(new Playwright.CreateOptions().setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD","1")));
             var browser = pw.chromium().launch(new BrowserType.LaunchOptions()
                     .setChannel("chrome").setHeadless(false).setChromiumSandbox(true))) {
            for (var path : List.of("/ok", "/json?city=A%2FB&page=2", "/vendor", "/denied", "/busy", "/redirect",
                    "/large", "/pdf", "/download", "/cancel", "/cancel-active")) {
                int before = calls.get();
                try (var context = browser.newContext(new Browser.NewContextOptions().setAcceptDownloads(false)
                        .setJavaScriptEnabled(false).setServiceWorkers(ServiceWorkerPolicy.BLOCK))) {
                    var page = context.newPage();
                    var reader = new ChromeDocument(context.newCDPSession(page), base + path,
                            () -> path.equals("/cancel") || path.equals("/cancel-active") && calls.get() > before);
                    if (path.startsWith("/cancel")) {
                        assertThatThrownBy(() -> reader.read(page)).isInstanceOf(IOException.class).hasMessage("Cancelled");
                        assertThat(calls.get()).isEqualTo(path.equals("/cancel") ? before : before + 1);
                        continue;
                    }
                    if (Set.of("/large", "/pdf", "/download").contains(path)) {
                        assertThatThrownBy(() -> reader.read(page)).isInstanceOf(ProtocolException.class);
                    } else {
                        var response = reader.read(page);
                        int expected = Map.of("/denied",403, "/busy",429, "/redirect",302).getOrDefault(path, 200);
                        assertThat(response.status()).isEqualTo(expected);
                        byte[] content = path.equals("/ok") ? html : json;
                        assertThat(response.body()).isEqualTo(expected == 200 ? content : new byte[0]);
                        if (expected == 429) assertThat(response.retryAfter()).isEqualTo("3600");
                    }
                    assertThat(calls.get()).as(path).isEqualTo(before + 1);
                }
            }
            assertThat(queries).containsExactly("city=A%2FB&page=2");
        } finally {
            server.stop(0);
        }
    }
}
