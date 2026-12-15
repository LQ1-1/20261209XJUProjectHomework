package com.examtracker.collector;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.time.Instant;

import static org.assertj.core.api.Assertions.*;

class RequestTargetTest {
    @Test
    void normalizationPreservesUnknownParametersAndEncodedPath() {
        var target = RequestTarget.of("HTTPS://EXAMPLE.org:443/a/../b/./c?z=DE&page=2#ignore");
        assertThat(target.normalized()).isEqualTo("https://example.org/b/c?z=DE&page=2");
        assertThat(target.hash()).hasSize(64).isEqualTo(RequestTarget.of(target.normalized()).hash());
        assertThat(RequestTarget.of("http://EXAMPLE.org.:80").normalized()).isEqualTo("http://example.org/");
        assertThat(RequestTarget.of("http://example.org//%2F?b&a").normalized()).isEqualTo("http://example.org//%2F?b&a");
        assertThat(RequestTarget.of("https://example.org/b/c?page=2&z=DE").hash()).isNotEqualTo(target.hash());
        assertThat(RequestTarget.of("https://example.org/b/c?z=DE&page=3").hash()).isNotEqualTo(target.hash());
        assertThatThrownBy(() -> RequestTarget.of("http://name@example.org")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void privateAndSpecialAddressesAreRejectedWithoutExternalDns() throws Exception {
        for (String ip : new String[]{"127.0.0.1","10.0.0.1","172.16.1.1","192.168.1.1","100.64.0.1",
                "169.254.169.254","0.0.0.0","::1","fc00::1","fe80::1","::ffff:192.168.0.1","2001:db8::1"}) {
            assertThat(PublicHttpTransport.PublicDns.allowed(InetAddress.getByName(ip))).as(ip).isFalse();
        }
    }

    @Test
    void retryAfterNeverShortensTheBudget() {
        var now = Instant.parse("2026-12-15T00:00:00Z");
        var minimum = now.plusSeconds(86400);
        assertThat(CollectionWorker.retryAt("60", now, minimum)).isEqualTo(minimum);
        assertThat(CollectionWorker.retryAt("bad", now, minimum)).isEqualTo(minimum);
        assertThat(CollectionWorker.retryAt("172800", now, minimum)).isEqualTo(now.plusSeconds(172800));
        assertThat(CollectionWorker.retryAt("Fri, 18 Dec 2026 00:00:00 GMT",now,minimum))
                .isEqualTo(Instant.parse("2026-12-18T00:00:00Z"));
    }
}
