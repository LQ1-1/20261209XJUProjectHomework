package com.examtracker.review;

import com.examtracker.admin.AdminMapper;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;

import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
@Transactional
@Validated
public class MissingPolicy {
    public record Values(@Min(1) @Max(100) int percent, @Positive int minimum, @Positive int absolute) {}
    public record Change(@NotNull @PositiveOrZero Long version, @JsonProperty(required = true) @Valid Values values) {}
    public record Policy(Long planId, long version, Values values, Values effective) {}

    private final MissingPolicyMapper db;
    private final AdminMapper audit;
    private final Clock clock;

    public Policy get(Long planId) {
        var defaults = db.defaults();
        if (planId == null) return new Policy(null,defaults.version(),defaults.values(),defaults.values());
        var row = db.source(planId);
        if (row == null) throw new ResponseStatusException(NOT_FOUND);
        var effective = new Values(row.percent() == null ? defaults.percent() : row.percent(),
                row.minimum() == null ? defaults.minimum() : row.minimum(),
                row.absolute() == null ? defaults.absolute() : row.absolute());
        boolean inherited = row.percent() == null && row.minimum() == null && row.absolute() == null;
        return new Policy(planId,row.version(),inherited ? null : effective,effective);
    }

    public Policy save(Long planId, @Valid Change input, long actor) {
        var v = input.values();
        var now = clock.instant();
        if (planId == null) {
            if (v == null) throw new ResponseStatusException(BAD_REQUEST);
            // The percentage row versions the entire set. All three writes commit together.
            if (db.percent(v.percent(),input.version(),now) != 1) throw new ResponseStatusException(CONFLICT);
            if (db.setting("review.missing_minimum",v.minimum(),now) != 1
                    || db.setting("review.missing_absolute",v.absolute(),now) != 1)
                throw new ResponseStatusException(CONFLICT);
            audit.log(actor,"MISSING_DEFAULTS_CHANGE",null);
        } else {
            if (db.override(planId,input.version(),v,actor,now) != 1) throw new ResponseStatusException(CONFLICT);
            audit.log(actor,v == null ? "MISSING_LIMITS_RESET" : "MISSING_LIMITS_CHANGE",planId);
        }
        return get(planId);
    }
}
