package com.examtracker.exam.session;

import com.examtracker.common.SupportedScope;
import com.examtracker.common.directory.DirectoryWriter;
import com.examtracker.exam.catalog.CatalogService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.time.*;
import java.util.*;

import static com.examtracker.exam.session.SessionData.*;
import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SessionService {
    private final SupportedScope supported;
    private final CatalogService catalog;
    private final SessionMapper mapper;
    private final DirectoryWriter writer;
    private final ObjectMapper json;
    private final Clock clock;
    private static final Set<String> ZONES = ZoneId.getAvailableZoneIds();

    public Detail get(long id) {
        return detail(DirectoryWriter.required(mapper, id));
    }

    public List<Revision> history(long id) {
        DirectoryWriter.required(mapper, id);
        return mapper.history(id);
    }

    private Detail detail(ExamSession s) {
        var data = new Input(s.getTypeId(), s.getLevelId(), s.getCountryId(), s.getCityId(), s.getCenterId(),
                s.getParentSessionId(), s.getExamDateStart(), s.getExamDateEnd(), s.getTimezone(), s.getStatus(),
                s.isPublished(), mapper.sources(s.getId()), mapper.windows(s.getId()), s.getVersion());
        return new Detail(s.getId(), data, s.getEntryType(), s.getUpdatedAt(), s.getArchiveAt());
    }

    @Transactional
    public Detail save(Long id, Input data, long actor) {
        return write(id, data, actor, null, null);
    }

    // Review owns the scope lock and version checks. Never rebuild another source's citations here.
    @Transactional
    public Detail publish(Long id, Input data, Long actor, long verification, Instant observedAt) {
        return write(id, data, actor, verification, observedAt);
    }

    private Detail write(Long id, Input data, Long actor, Long verification, Instant observedAt) {
        if ((id == null) != (data.version() == null)) throw new ResponseStatusException(BAD_REQUEST);
        if (mapper.lockType(data.typeId()) == null) throw new ResponseStatusException(NOT_FOUND);
        if (!supported.includes(data.countryId(), data.typeId())) throw new ResponseStatusException(BAD_REQUEST);
        catalog.validateSelection(data.typeId(), data.levelId());
        var start = data.examDateStart();
        var end = data.examDateEnd() == null ? start : data.examDateEnd();
        if (end.isBefore(start) || end.getYear() >= 9999 || start.getYear() < 1000)
            throw new ResponseStatusException(BAD_REQUEST, "Invalid exam dates");
        String zone = zoneFor(data);
        var windows = validateWindows(data, end);
        var urls = new TreeSet<>(data.sourceUrls());
        urls.forEach(SessionService::checkUrl);

        var row = id == null ? new ExamSession() : DirectoryWriter.required(mapper, id);
        if (id != null) {
            if (!row.getVersion().equals(data.version()) || row.getTypeId() != data.typeId()
                    || !Objects.equals(row.getLevelId(), data.levelId()) || row.getCountryId() != data.countryId()
                    || !Objects.equals(row.getParentSessionId(), data.parentSessionId()))
                throw new ResponseStatusException(CONFLICT);
            boolean changed = !row.getExamDateStart().equals(start)
                    || !Objects.equals(row.getExamDateEnd(), start.equals(end) ? null : end);
            if (changed && (!row.getArchiveAt().isAfter(clock.instant()) || data.status() != Status.RESCHEDULED))
                throw new ResponseStatusException(CONFLICT, "Archived or unconfirmed date change");
            if (mapper.children(id) > 0 && (!Objects.equals(row.getCityId(), data.cityId())
                    || !Objects.equals(row.getCenterId(), data.centerId())))
                throw new ResponseStatusException(CONFLICT, "Cannot move an existing parent");
        } else if (data.status() != Status.SCHEDULED) {
            throw new ResponseStatusException(BAD_REQUEST, "New session must be scheduled");
        }

        row.setTypeId(data.typeId());
        row.setLevelId(data.levelId());
        row.setCountryId(data.countryId());
        row.setCityId(data.cityId());
        row.setCenterId(data.centerId());
        row.setParentSessionId(data.parentSessionId());
        row.setExamDateStart(start);
        row.setExamDateEnd(start.equals(end) ? null : end);
        row.setTimezone(zone);
        row.setArchiveAt(end.plusDays(1).atStartOfDay(ZoneId.of(zone)).toInstant());
        row.setStatus(data.status());
        row.setPublished(data.published());
        if (verification == null) row.setEntryType("MANUAL");
        else if (id == null) row.setEntryType("AUTOMATIC");
        checkParent(row);

        var existing = mapper.duplicate(row);
        Long version = data.version();
        if (existing != null && !existing.getId().equals(id)) {
            if (verification != null || id != null || data.centerId() == null || !Objects.equals(existing.getParentSessionId(), data.parentSessionId())
                    || !existing.getArchiveAt().isAfter(clock.instant()) || existing.getStatus() != data.status()
                    || existing.isPublished() != data.published())
                throw new ResponseStatusException(CONFLICT, "Review existing session " + existing.getId());
            for (Window old : mapper.windows(existing.getId())) {
                Window added = windows.putIfAbsent(old.slotKey(), old);
                if (added != null && !old.equals(added))
                    throw new ResponseStatusException(CONFLICT, "Conflicting registration window");
            }
            if (mapper.sources(existing.getId()).containsAll(urls)
                    && mapper.windows(existing.getId()).size() == windows.size()) return detail(existing);
            row = existing;
            version = existing.getVersion();
        }

        writer.save(mapper, row, version, actor, "EXAM_SESSION");
        long savedId = row.getId();
        for (Window old : mapper.windows(savedId)) {
            if (old.equals(windows.get(old.slotKey()))) windows.remove(old.slotKey());
            else mapper.retire(savedId, old.slotKey());
        }
        windows.values().forEach(w -> mapper.addWindow(savedId, w));
        if (verification == null) {
            if (id != null) mapper.clearSources(savedId);
            for (String url : urls) {
                mapper.ensureSource(url);
                mapper.cite(savedId, url, clock.instant());
            }
        } else {
            mapper.citeVerified(savedId, verification, observedAt);
        }
        var result = detail(row);
        mapper.record(savedId, row.getVersion(), actor, json.writeValueAsString(result.data()));
        return result;
    }

    private String zoneFor(Input input) {
        if (input.cityId() != null) {
            String zone = mapper.locationZone(input);
            if (zone == null) throw new ResponseStatusException(BAD_REQUEST, "Invalid location");
            return zone;
        }
        if (input.centerId() != null || mapper.activeCountry(input.countryId()) != 1
                || input.timezone() == null || !ZONES.contains(input.timezone()))
            throw new ResponseStatusException(BAD_REQUEST, "National schedule needs explicit timezone");
        return input.timezone();
    }

    private void checkParent(ExamSession child) {
        if (child.getParentSessionId() == null) return;
        var parent = DirectoryWriter.required(mapper, child.getParentSessionId());
        if (parent.getCenterId() != null || child.getCityId() == null
                || !parent.getTypeId().equals(child.getTypeId())
                || !Objects.equals(parent.getLevelId(), child.getLevelId())
                || !parent.getCountryId().equals(child.getCountryId())
                || (parent.getCityId() != null && (child.getCenterId() == null
                    || !parent.getCityId().equals(child.getCityId())))
                || (child.getId() == null && (!parent.getExamDateStart().equals(child.getExamDateStart())
                    || !Objects.equals(parent.getExamDateEnd(), child.getExamDateEnd()))))
            throw new ResponseStatusException(BAD_REQUEST, "Invalid parent scope or date");
    }

    private Map<String,Window> validateWindows(Input data, LocalDate end) {
        Map<String,Window> windows = new TreeMap<>();
        for (Window w : data.windows()) {
            if (windows.put(w.slotKey(), w) != null
                    || (w.openingMode() == Opening.FIXED_DATE) != (w.startDate() != null)
                    || (w.startDate() != null && (w.startDate().isAfter(end) || w.startDate().getYear() < 1000))
                    || (w.startTime() != null && (w.startDate() == null || w.startTime().getSecond() != 0
                        || w.startTime().getNano() != 0))
                    || (w.timezone() != null && !ZONES.contains(w.timezone())))
                throw new ResponseStatusException(BAD_REQUEST, "Invalid registration date or slot");
            if (w.address() == null) continue;
            if (w.address().isBlank()) throw new ResponseStatusException(BAD_REQUEST);
            switch (w.method()) {
                case ONLINE -> checkUrl(w.address());
                case EMAIL -> {
                    if (!w.address().matches("[^@\\s]+@[^@\\s]+[.][^@\\s]+"))
                        throw new ResponseStatusException(BAD_REQUEST);
                }
                case PHONE -> {
                    if (!w.address().matches("[+()0-9 .-]{3,64}") || !w.address().matches(".*[0-9].*"))
                        throw new ResponseStatusException(BAD_REQUEST);
                }
                default -> { /* Free text, never rendered as a link. */ }
            }
        }
        return windows;
    }

    private static void checkUrl(String value) {
        try {
            var url = URI.create(value);
            if (url.getHost() != null && url.getUserInfo() == null
                    && ("https".equalsIgnoreCase(url.getScheme()) || "http".equalsIgnoreCase(url.getScheme()))) return;
        } catch (IllegalArgumentException ignored) {
            // Do not echo untrusted URLs in errors.
        }
        throw new ResponseStatusException(BAD_REQUEST, "Invalid public URL");
    }
}
