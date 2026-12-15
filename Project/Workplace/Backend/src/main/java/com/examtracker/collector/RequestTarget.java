package com.examtracker.collector;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;

record RequestTarget(String host, String normalized, String hash) {
    static RequestTarget of(String url) {
        var uri = URI.create(url);
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        if (!Set.of("http", "https").contains(scheme) || uri.getHost() == null || uri.getRawUserInfo() != null
                || uri.getPort() == 0 || uri.getPort() > 65535) throw new IllegalArgumentException("Invalid target");
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        if (host.length() > 253 || host.contains("%")) throw new IllegalArgumentException("Invalid host");
        int port = uri.getPort();
        boolean standard = port == -1 || port == (scheme.equals("https") ? 443 : 80);
        String key = scheme + "://" + host + (standard ? "" : ":" + port) + path(uri.getRawPath())
                + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return new RequestTarget(host, key, HexFormat.of().formatHex(hash));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    // URI.normalize also collapses repeated slashes, which can change the resource.
    private static String path(String raw) {
        if (raw.isEmpty()) return "/";
        var parts = new ArrayList<String>();
        for (var segment : raw.substring(1).split("/", -1)) {
            if ("..".equals(segment)) {
                if (!parts.isEmpty()) parts.removeLast();
            } else if (!".".equals(segment)) {
                parts.add(segment);
            }
        }
        if (raw.endsWith("/.") || raw.endsWith("/..")) parts.add("");
        return "/" + String.join("/", parts);
    }
}
