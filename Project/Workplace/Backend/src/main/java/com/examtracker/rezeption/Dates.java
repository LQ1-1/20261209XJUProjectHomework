package com.examtracker.rezeption;

import java.time.*;
import java.time.temporal.TemporalAdjusters;

record Dates(LocalDate from, LocalDate to) {
    Dates {
        if (from == null || to == null || from.isAfter(to) || from.getYear() < 1000 || to.getYear() > 9999)
            throw new IllegalArgumentException();
    }

    static Dates parse(String period, LocalDate today) {
        return switch (period) {
            case "TODAY" -> new Dates(today, today);
            case "NEXT_WEEK" -> {
                var monday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
                yield new Dates(monday, monday.plusDays(6));
            }
            case "NEXT_MONTH" -> {
                var month = YearMonth.from(today).plusMonths(1);
                yield new Dates(month.atDay(1), month.atEndOfMonth());
            }
            default -> {
                var parts = period.split("/", -1);
                if (parts.length > 2) throw new IllegalArgumentException();
                yield new Dates(LocalDate.parse(parts[0]), LocalDate.parse(parts[parts.length-1]));
            }
        };
    }
}
