package com.examtracker.collector.staging;

import com.examtracker.collector.SampleCache;
import com.examtracker.datasource.PagePolicy;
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
import java.util.ArrayList;
import java.util.Arrays;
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
    Preview inspect(@PathVariable long id, @RequestParam long version,
                    @RequestParam(required=false) List<Integer> pageSizes, HttpServletRequest request) throws IOException {
        var plan = draft(id, version);
        if (request.getContentLengthLong() > PagePolicy.MAX_BYTES) throw new ResponseStatusException(PAYLOAD_TOO_LARGE);
        var bytes = request.getInputStream().readNBytes(PagePolicy.MAX_BYTES + 1);
        if (bytes.length > PagePolicy.MAX_BYTES) throw new ResponseStatusException(PAYLOAD_TOO_LARGE);
        // Raw bytes stay in memory, including multi-page samples. No multipart temporary files.
        List<byte[]> pages = new ArrayList<>();
        if (pageSizes == null) pages.add(bytes);
        else {
            if (pageSizes.isEmpty() || pageSizes.size() > PagePolicy.from(plan.draft().settings()).maximum())
                throw new ResponseStatusException(BAD_REQUEST);
            int offset = 0;
            for (Integer size : pageSizes) {
                if (size == null || size <= 0 || size > bytes.length-offset) throw new ResponseStatusException(BAD_REQUEST);
                pages.add(Arrays.copyOfRange(bytes,offset,offset+size));
                offset += size;
            }
            if (offset != bytes.length) throw new ResponseStatusException(BAD_REQUEST);
        }
        return preview(plan, pages, cache.manual(id, plan.draft().targetHash(), pages));
    }

    @PostMapping("/online-preview")
    Preview online(@PathVariable long id, @RequestParam long version) {
        var plan = draft(id, version);
        var pages = cache.preview(sources.onlineTest(id, version));
        if (pages == null) throw new ResponseStatusException(NOT_FOUND);
        return preview(plan, pages, null);
    }

    @PostMapping("/reparse")
    Preview reparse(@PathVariable long id, @RequestParam long version) {
        var plan = draft(id, version);
        var pages = cache.manual(id, plan.draft().targetHash());
        if (pages == null) throw new ResponseStatusException(NOT_FOUND);
        return preview(plan, pages, null);
    }

    @DeleteMapping
    @ResponseStatus(NO_CONTENT)
    void clear(@PathVariable long id) { cache.clear(id); }

    private Detail draft(long id, long version) {
        var plan = sources.get(id);
        if (plan.version() != version || plan.draft() == null) throw new ResponseStatusException(CONFLICT);
        return plan;
    }

    private Preview preview(Detail plan, List<byte[]> pages, Instant expiresAt) {
        var result = parser.parsePages(plan.scope().countryId(),plan.scope().typeId(),plan.draft().settings(),pages);
        return new Preview(result.complete(), result.failure(), result.rows().size(), result.validCount(),
                result.rows().stream().limit(50).toList(), expiresAt);
    }
}
