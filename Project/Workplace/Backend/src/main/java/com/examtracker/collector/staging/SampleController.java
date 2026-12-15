package com.examtracker.collector.staging;

import com.examtracker.collector.SampleCache;
import com.examtracker.datasource.SourceData.Detail;
import com.examtracker.datasource.SourceService;
import com.examtracker.parser.ParsedBatch;
import com.examtracker.parser.ScheduleParser;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

import static org.springframework.http.HttpStatus.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/sources/{id}/sample")
class SampleController {
    private final SourceService sources;
    private final ScheduleParser parser;
    private final SampleCache cache;

    record Preview(boolean complete, String failure, int total, int valid, List<ParsedBatch.Entry> rows,
                   Instant expiresAt) {}

    @PostMapping(consumes = {"text/plain","application/octet-stream","text/html","application/json"})
    Preview inspect(@PathVariable long id, @RequestParam long version, HttpServletRequest request) throws IOException {
        var plan = draft(id, version);
        int limit = 2 * 1024 * 1024;
        if (request.getContentLengthLong() > limit) throw new ResponseStatusException(PAYLOAD_TOO_LARGE);
        var bytes = request.getInputStream().readNBytes(limit + 1);
        if (bytes.length > limit) throw new ResponseStatusException(PAYLOAD_TOO_LARGE);
        return preview(plan, bytes, cache.manual(id, plan.draft().targetHash(), bytes));
    }

    @PostMapping("/online-preview")
    Preview online(@PathVariable long id, @RequestParam long version) {
        var plan = draft(id, version);
        byte[] bytes = cache.preview(sources.onlineTest(id, version));
        if (bytes == null) throw new ResponseStatusException(NOT_FOUND);
        return preview(plan, bytes, null);
    }

    @PostMapping("/reparse")
    Preview reparse(@PathVariable long id, @RequestParam long version) {
        var plan = draft(id, version);
        byte[] bytes = cache.manual(id, plan.draft().targetHash());
        if (bytes == null) throw new ResponseStatusException(NOT_FOUND);
        return preview(plan, bytes, null);
    }

    @DeleteMapping
    @ResponseStatus(NO_CONTENT)
    void clear(@PathVariable long id) { cache.clear(id); }

    private Detail draft(long id, long version) {
        var plan = sources.get(id);
        if (plan.version() != version || plan.draft() == null) throw new ResponseStatusException(CONFLICT);
        return plan;
    }

    private Preview preview(Detail plan, byte[] bytes, Instant expiresAt) {
        var result = parser.parse(plan.scope().countryId(),plan.scope().typeId(),plan.draft().settings(),bytes);
        return new Preview(result.complete(), result.failure(), result.rows().size(), result.validCount(),
                result.rows().stream().limit(50).toList(), expiresAt);
    }
}
