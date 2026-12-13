package com.examtracker.exam.session;

import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDate;
import java.util.List;

import static com.examtracker.exam.session.SessionData.Status;
import static org.springframework.http.HttpStatus.BAD_REQUEST;

public record Search(List<Long> languageIds, List<Long> brandIds, List<Long> typeIds, List<Long> levelIds,
                     List<Long> countryIds, List<Long> cityIds, List<Long> centerIds, List<Status> statuses,
                     LocalDate examFrom, LocalDate examTo, LocalDate registrationFrom, LocalDate registrationTo,
                     Scope scope, Sort sort, Integer page, Integer size) {
    public enum Scope { CURRENT, HISTORY, ALL }
    public enum Sort { EXAM_ASC, EXAM_DESC, REGISTRATION_ASC, REGISTRATION_DESC, UPDATED_DESC }

    public Search {
        scope = scope == null ? Scope.CURRENT : scope;
        sort = sort == null ? Sort.EXAM_ASC : sort;
        page = page == null ? 1 : page;
        size = size == null ? 20 : size;
        if (page < 1 || !List.of(10, 20, 50, 100).contains(size)
                || reversed(examFrom, examTo) || reversed(registrationFrom, registrationTo))
            throw new ResponseStatusException(BAD_REQUEST, "Invalid pagination or date range");
    }

    private static boolean reversed(LocalDate start, LocalDate end) {
        return start != null && end != null && end.isBefore(start);
    }

    public long offset() { return (page - 1L) * size; }

    public boolean matches(LocalDate date) {
        return date != null && (registrationFrom != null || registrationTo != null)
                && (registrationFrom == null || !date.isBefore(registrationFrom))
                && (registrationTo == null || !date.isAfter(registrationTo));
    }
}
