package com.examtracker.collector;

import com.examtracker.collector.CollectionTransport.Response;
import com.google.gson.JsonObject;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.CDPSession;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import com.microsoft.playwright.options.WaitUntilState;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static com.examtracker.datasource.PagePolicy.MAX_BYTES;

/** One isolated Chrome navigation. No profile, page scripts, follow-up requests or retries. */
final class ChromeDocument {
    private static final int TIMEOUT_MS = 25_000;

    static final class Unavailable extends IOException {}

    static Response get(RequestTarget target, InetAddress address, BooleanSupplier cancelled) throws IOException {
        String url = target.normalized();
        String ip = address instanceof Inet6Address ? "[" + address.getHostAddress() + "]" : address.getHostAddress();
        // Pin the validated DNS answer while preserving HTTPS hostname and certificate verification.
        var options = new BrowserType.LaunchOptions().setChannel("chrome").setHeadless(false)
                .setChromiumSandbox(true).setTimeout(12_000).setArgs(List.of(
                        "--host-resolver-rules=MAP " + target.host() + " " + ip + ", MAP * ~NOTFOUND",
                        "--no-proxy-server", "--disable-quic"));
        var env = Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1");
        boolean started = false;
        try (var playwright = Playwright.create(new Playwright.CreateOptions().setEnv(env));
             var browser = playwright.chromium().launch(options);
             var context = browser.newContext(new Browser.NewContextOptions().setAcceptDownloads(false)
                     .setJavaScriptEnabled(false).setServiceWorkers(ServiceWorkerPolicy.BLOCK))) {
            var page = context.newPage();
            var reader = new ChromeDocument(context.newCDPSession(page), url, cancelled);
            started = true;
            return reader.read(page);
        } catch (RuntimeException failure) {
            if (!started) throw new Unavailable();
            throw new IOException("Chrome navigation failed");
        }
    }

    private final CDPSession session;
    private final String url;
    private final BooleanSupplier cancelled;
    private final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT_MS);
    private String navigation;
    private Response response;
    private IOException problem;

    private ChromeDocument(CDPSession session, String url, BooleanSupplier cancelled) {
        this.session = session;
        this.url = url;
        this.cancelled = cancelled;
    }

    private Response read(Page page) throws IOException {
        // Intercept both stages, including redirects, before the browser can render any response.
        session.on("Fetch.requestPaused", this::paused);
        session.send("Fetch.enable", new JsonObject(), timeout());
        try {
            page.navigate(url, new Page.NavigateOptions().setWaitUntil(WaitUntilState.COMMIT).setTimeout(remainingMillis()));
        } catch (PlaywrightException stopped) {
            // The sole navigation is intentionally terminated after reading its response stream.
            if (problem == null && response == null) throw new IOException("Chrome navigation failed");
        }
        if (problem != null) throw problem;
        if (response == null) throw new ProtocolException("Missing browser response");
        remainingMillis();
        return response;
    }

    private long remainingMillis() throws IOException {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new IOException("Cancelled");
        long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
        if (remaining <= 0) throw new SocketTimeoutException();
        return remaining;
    }

    private CDPSession.SendOptions timeout() throws IOException {
        return new CDPSession.SendOptions().setTimeout(Math.min(10_000, remainingMillis()));
    }

    private void paused(JsonObject event) {
        var request = event.getAsJsonObject("request");
        var id = event.get("requestId").getAsString();
        var params = new JsonObject();
        params.addProperty("requestId", id);
        if (url.equals(request.get("url").getAsString()) && "GET".equals(request.get("method").getAsString())
                && "Document".equals(event.get("resourceType").getAsString())) {
            try {
                remainingMillis();
                if (event.has("responseErrorReason")) throw new IOException("Network error");
                if (navigation == null && !event.has("responseStatusCode")) {
                    navigation = id;
                    params.addProperty("interceptResponse", true);
                    session.send("Fetch.continueRequest", params, timeout());
                    return;
                }
                if (id.equals(navigation) && event.has("responseStatusCode") && response == null)
                    response = receive(event, params);
            } catch (IOException failure) {
                problem = failure;
            }
        }
        var abort = new JsonObject();
        abort.addProperty("requestId", id);
        abort.addProperty("errorReason", "Aborted");
        session.send("Fetch.failRequest", abort, new CDPSession.SendOptions().setTimeout(1000));
    }

    private Response receive(JsonObject event, JsonObject params) throws IOException {
        int status = event.get("responseStatusCode").getAsInt();
        var headers = new TreeMap<String,String>(String.CASE_INSENSITIVE_ORDER);
        for (var value : event.getAsJsonArray("responseHeaders")) {
            var header = value.getAsJsonObject();
            headers.put(header.get("name").getAsString(), header.get("value").getAsString());
        }
        String retry = headers.get("Retry-After");
        if (status != 200) return new Response(status, retry, new byte[0]);
        String type = headers.getOrDefault("Content-Type", "").split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
        boolean supported = switch (type) {
            case "text/html", "application/xhtml+xml", "application/json", "text/json", "text/plain" -> true;
            default -> type.startsWith("application/") && type.endsWith("+json");
        };
        String disposition = headers.getOrDefault("Content-Disposition", "inline").split(";", 2)[0].strip();
        if (!supported || !"inline".equalsIgnoreCase(disposition))
            throw new ProtocolException("Expected inline HTML or JSON");
        var stream = session.send("Fetch.takeResponseBodyAsStream", params, timeout()).get("stream").getAsString();
        var read = new JsonObject();
        read.addProperty("handle", stream);
        var body = new ByteArrayOutputStream();
        while (true) {
            read.addProperty("size", Math.min(65536, MAX_BYTES + 1 - body.size()));
            var chunk = session.send("IO.read", read, timeout());
            String data = chunk.get("data").getAsString();
            var bytes = chunk.has("base64Encoded") && chunk.get("base64Encoded").getAsBoolean()
                    ? Base64.getDecoder().decode(data) : data.getBytes(StandardCharsets.UTF_8);
            if (body.size() + bytes.length > MAX_BYTES) throw new ProtocolException("Response too large");
            body.writeBytes(bytes);
            if (chunk.get("eof").getAsBoolean()) break;
        }
        return new Response(status, retry, body.toByteArray());
    }
}
