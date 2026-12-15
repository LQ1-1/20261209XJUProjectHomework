package com.examtracker.collector;

import com.examtracker.datasource.SourceData.PlanChanged;
import com.examtracker.datasource.SourceData.ScopeChanged;
import lombok.RequiredArgsConstructor;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.Timeout;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.io.IOException;
import java.net.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@Component
@RequiredArgsConstructor
class PublicHttpTransport implements CollectionTransport {
    private static final int LIMIT = 2 * 1024 * 1024;
    private final DispatchMapper db;
    private final ConcurrentHashMap<Long, HttpGet> active = new ConcurrentHashMap<>();

    @TransactionalEventListener(classes = {PlanChanged.class, ScopeChanged.class})
    public void cancelUnused() {
        active.forEach((id, request) -> {
            if (db.remaining(id) == 0) request.cancel();
        });
    }

    // Validate at connection resolution, including every DNS answer, without a second lookup.
    static class PublicDns implements DnsResolver {
        @Override
        public InetAddress[] resolve(String host) throws UnknownHostException {
            var addresses = InetAddress.getAllByName(host);
            for (var ip : addresses) if (!allowed(ip)) throw new UnknownHostException("Non-public destination");
            return addresses;
        }

        @Override
        public String resolveCanonicalHostname(String host) { return host; }

        static boolean allowed(InetAddress ip) {
            if (ip.isAnyLocalAddress() || ip.isLoopbackAddress() || ip.isLinkLocalAddress()
                    || ip.isSiteLocalAddress() || ip.isMulticastAddress()) return false;
            byte[] b = ip.getAddress();
            int a = b[0] & 255, n = b[1] & 255, m = b[2] & 255;
            if (b.length == 16) {
                return (a & 0xe0) == 0x20 && !(a == 0x20 && (n == 2 || n == 1
                        && (m <= 1 || m == 13 && (b[3] & 255) == 184))) && !(a == 0x3f && n == 0xff);
            }
            return a != 0 && a < 224 && !(a == 100 && n >= 64 && n < 128)
                    && !(a == 192 && (n == 0 && (m == 0 || m == 2) || n == 88 && m == 99))
                    && !(a == 198 && (n == 18 || n == 19 || n == 51 && m == 100))
                    && !(a == 203 && n == 0 && m == 113);
        }
    }

    @Override
    public Response get(long id, String url) throws IOException {
        var uri = URI.create(url);
        var target = RequestTarget.of(url);
        // Only DNS names on the standard HTTP(S) ports. Literal IPs can bypass a custom resolver.
        int port = uri.getPort();
        if (!target.host().matches("[a-z0-9.-]+[.][a-z]{2,63}")
                || port != -1 && port != (uri.getScheme().equalsIgnoreCase("https") ? 443 : 80))
            throw new UnknownHostException("Unsupported destination");
        var request = new HttpGet(uri);
        var connections = PoolingHttpClientConnectionManagerBuilder.create()
                .setDnsResolver(new PublicDns())
                .setDefaultConnectionConfig(ConnectionConfig.custom().setConnectTimeout(5, TimeUnit.SECONDS)
                        .setSocketTimeout(10, TimeUnit.SECONDS).build()).build();
        try (var client = HttpClients.custom().setConnectionManager(connections)
                .disableRedirectHandling().disableAutomaticRetries().disableCookieManagement()
                .disableContentCompression().setUserAgent("ExamTracker/1.0")
                .setDefaultRequestConfig(RequestConfig.custom().setResponseTimeout(Timeout.ofSeconds(10)).build())
                .build()) {
            active.put(id, request);
            if (db.remaining(id) == 0) throw new IOException("Cancelled");
            return client.execute(request, response -> {
                var retry = response.getFirstHeader("Retry-After");
                byte[] body = new byte[0];
                if (response.getCode() == 200 && response.getEntity() != null) {
                    body = response.getEntity().getContent().readNBytes(LIMIT + 1);
                    if (body.length > LIMIT) {
                        request.cancel();
                        throw new ProtocolException("Response too large");
                    }
                } else {
                    request.cancel();
                }
                return new Response(response.getCode(), retry == null ? null : retry.getValue(), body);
            });
        } finally {
            active.remove(id);
        }
    }
}
