package com.examtracker.collector;

import java.io.IOException;

interface CollectionTransport {
    int LIMIT = 2 * 1024 * 1024;
    enum Mode { CHROME }
    Mode mode();
    record Response(int status, String retryAfter, byte[] body) {}
    Response get(long requestId, String url) throws IOException;
}
