package com.examtracker.collector;

import java.io.IOException;

@FunctionalInterface
interface CollectionTransport {
    record Response(int status, String retryAfter, byte[] body) {}
    Response get(long requestId, String url) throws IOException;
}
