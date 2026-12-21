package com.examtracker.exam.session;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PublicSchedule {
    private final SearchService search;
    private final SearchMapper mapper;
    private final Clock clock;

    public record Results(long total, int page, int size, List<?> items) {}
    public record Evidence(Long sessionId, String sourceUrl, Instant verifiedAt) {}
    public record Site(long centerId, String name, long cityId, String officialUrl,
                       String sessionAvailability, Evidence evidence) {}

    public Results exams(Search query) {
        var page = search.search(query, false);
        return new Results(page.total(), page.page(), page.size(), page.items());
    }

    // Search the full result set, not just the first page. Only a normalized single
    // country/type query with default public status and scope may establish proof.
    public List<Site> centers(Search q) {
        if (q.scope() != Search.Scope.CURRENT || q.statuses() != null) throw new IllegalArgumentException();
        Instant now = clock.instant();
        var matching = proofs(q, now);
        var current = matching;
        if (q.examFrom() != null || q.examTo() != null || q.registrationFrom() != null || q.registrationTo() != null) {
            current = proofs(new Search(null, null, q.typeIds(), q.levelIds(), q.countryIds(), q.cityIds(),
                    q.centerIds(), null, null, null, null, null, null, null, 1, 10), now);
        }
        var result = new ArrayList<Site>();
        for (var site : mapper.sites(q)) {
            Long id = matching.getOrDefault(site.id(), current.get(site.id()));
            if (id == null && site.sourceUrl() == null) continue;
            String status = matching.containsKey(site.id()) ? "HAS_MATCHING_SESSIONS"
                    : id != null ? "NO_SESSIONS_IN_RANGE" : "NO_CURRENT_SESSIONS";
            result.add(new Site(site.id(), site.name(), site.cityId(), site.officialUrl(), status,
                    new Evidence(id, site.sourceUrl(), site.verifiedAt())));
        }
        return result;
    }

    private Map<Long,Long> proofs(Search q, Instant now) {
        var result = new HashMap<Long,Long>();
        for (var row : mapper.evidence(q, now)) result.put(row.centerId(), row.sessionId());
        return result;
    }
}
