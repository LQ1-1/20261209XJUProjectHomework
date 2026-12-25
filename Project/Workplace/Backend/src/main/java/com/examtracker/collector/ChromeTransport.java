package com.examtracker.collector;

import com.examtracker.datasource.SourceData.PlanChanged;
import com.examtracker.datasource.SourceData.ScopeChanged;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.io.IOException;
import java.net.*;
import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
@RequiredArgsConstructor
class ChromeTransport implements CollectionTransport {
    private final DispatchMapper db;
    private final ConcurrentHashMap<Long, AtomicBoolean> active = new ConcurrentHashMap<>();

    @Override
    public Mode mode() { return Mode.CHROME; }

    @TransactionalEventListener(classes = {PlanChanged.class, ScopeChanged.class})
    public void cancelUnused() {
        active.forEach((id, cancelled) -> {
            if (db.remaining(id) == 0) cancelled.set(true);
        });
    }

    @Override
    public Response get(long id, String url) throws IOException {
        var target = checkedTarget(url);
        var cancelled = new AtomicBoolean();
        active.put(id, cancelled);
        try {
            if (db.remaining(id) == 0 || cancelled.get()) throw new IOException("Cancelled");
            var address = publicAddress(InetAddress.getAllByName(target.host()));
            if (cancelled.get()) throw new IOException("Cancelled");
            return ChromeDocument.get(target, address, cancelled::get);
        } finally {
            active.remove(id, cancelled);
        }
    }

    // Only DNS hostnames on standard ports can be pinned to a checked address.
    static RequestTarget checkedTarget(String url) throws ProtocolException {
        try {
            var uri = URI.create(url);
            if (!uri.isAbsolute() || uri.getRawFragment() != null) throw new ProtocolException("Invalid URL");
            var target = RequestTarget.of(uri.toASCIIString());
            String host = target.host();
            int port = uri.getPort();
            if (!host.matches("[a-z0-9.-]+[.][a-z]{2,63}") || host.endsWith(".localhost")
                    || port != -1 && port != (uri.getScheme().equalsIgnoreCase("https") ? 443 : 80))
                throw new ProtocolException("Unsupported destination");
            return target;
        } catch (IllegalArgumentException invalid) {
            throw new ProtocolException("Invalid URL");
        }
    }

    // Reject the whole answer if even one address is not public.
    static InetAddress publicAddress(InetAddress[] addresses) throws UnknownHostException {
        if (addresses.length == 0) throw new UnknownHostException("No DNS result");
        for (var ip : addresses) if (!allowed(ip)) throw new UnknownHostException("Non-public destination");
        return Arrays.stream(addresses).filter(a -> a instanceof Inet4Address).findFirst().orElse(addresses[0]);
    }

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
