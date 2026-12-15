package com.examtracker.parser;

import com.examtracker.datasource.SourceData.Outcome;
import com.examtracker.exam.session.SessionData.*;

import java.time.LocalDate;
import java.util.List;

public record ParsedBatch(List<Entry> rows, String failure) {
    public record Entry(String examName, Long levelId, String levelName, LocalDate examDateStart, LocalDate examDateEnd,
                        String cityName, Long cityId, String centerName, Long centerId, Status status,
                        List<Window> windows, List<String> issues) {
        public boolean valid() { return issues.isEmpty(); }
    }

    public int validCount() { return (int) rows.stream().filter(Entry::valid).count(); }
    public boolean complete() { return failure == null; }
    public Outcome outcome() {
        if (!complete()) return Outcome.FAILED;
        return rows.isEmpty() ? Outcome.CONFIRMED_EMPTY : Outcome.RECORDS;
    }

    static ParsedBatch rejected(String reason) { return new ParsedBatch(List.of(), reason); }
}
