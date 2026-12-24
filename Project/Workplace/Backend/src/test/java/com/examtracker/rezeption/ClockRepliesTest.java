package com.examtracker.rezeption;

import org.junit.jupiter.api.Test;
import java.time.*;
import static org.assertj.core.api.Assertions.assertThat;

class ClockRepliesTest {
    private final Instant instant = Instant.parse("2026-12-31T16:05:00Z");
    private final ZonedDateTime shanghai = instant.atZone(ZoneId.of("Asia/Shanghai"));
    private final ZonedDateTime berlin = instant.atZone(ZoneId.of("Europe/Berlin"));

    @Test
    void calendarUsesLocalYearAndToleratesTheScreenshotTypo() {
        for (String question : new String[]{"今年是那一年","今年是哪一年？","请问，今年是几几年？","现在是哪年"})
            assertThat(ClockReplies.answer(question,shanghai)).as(question).isEqualTo("今年是 2027 年。");
        assertThat(ClockReplies.answer("What year is it?",berlin)).contains("2026");
        assertThat(ClockReplies.answer("今天几号",shanghai)).contains("2027年1月1日","星期五");
        assertThat(ClockReplies.answer("今天星期几？",berlin)).isEqualTo("今天是星期四。");
        assertThat(ClockReplies.answer("What is today's date?",berlin)).contains("December 31, 2026");
    }

    @Test
    void localTimeAndExamDatesAreDistinct() {
        assertThat(ClockReplies.answer("现在几点了？",shanghai)).contains("00:05","Asia/Shanghai");
        assertThat(ClockReplies.answer("What time is it?",berlin)).contains("17:05","Europe/Berlin");
        for (String question : new String[]{"今天","今年的 Goethe 考试日期","明天几点考试？","现在几点开始报名","今天几号有考试？","What year was Mozart born?"})
            assertThat(ClockReplies.answer(question,shanghai)).as(question).isNull();
    }
}
