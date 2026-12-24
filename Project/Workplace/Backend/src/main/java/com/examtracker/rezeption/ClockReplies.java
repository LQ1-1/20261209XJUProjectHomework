package com.examtracker.rezeption;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

// Only match complete questions. A date fragment inside an exam query is a search filter.
final class ClockReplies {
    private ClockReplies() {}

    static String answer(String message, ZonedDateTime now) {
        String q = message.toLowerCase(Locale.ROOT).strip()
                .replaceFirst("^(?:你好[，, ]*)?(?:请问一下|请问|告诉我|我想知道|麻烦告诉我|please tell me |can you tell me )?[，, ]*", "")
                .replaceFirst("[呀啊呢吗吧嘛？?！!。.,， ]+$", "")
                .replaceAll("\\s+", " ");
        if (q.matches(".*\\p{IsHan}.*")) {
            q = q.replace(" ", "");
            if (q.matches("(?:今年|现在|当前)(?:是)?(?:公元)?(?:[哪那]一?年|多少年|几几?年|什么年份?|多少年份)|当前年份"))
                return "今年是 " + now.getYear() + " 年。";
            if (q.matches("(?:今天|现在|当前)?(?:是)?(?:几月几[号日]|几[号日]|什么日期|[哪那]一天)(?:[，,]?(?:星期|周)几)?|(?:今天|当前)的?日期(?:是什么)?"))
                return "今天是 " + format(now,"uuuu年M月d日 EEEE",Locale.CHINA) + "。";
            if (q.matches("(?:今天|现在)?(?:是)?(?:星期|周|礼拜)几"))
                return "今天是" + format(now,"EEEE",Locale.CHINA) + "。";
            if (q.matches("(?:现在|当前)?(?:是)?几点(?:钟|几分)?(?:了)?|(?:现在|当前)的?时间(?:是多少|是什么)?"))
                return "现在是 " + format(now,"HH:mm",Locale.CHINA) + "（" + now.getZone() + "）。";
        }
        q = q.replace("’","'").replaceFirst("^what's ", "what is ");
        return switch (q) {
            case "what year is it", "what year is this", "what is the current year", "what year are we in" ->
                    "It’s " + now.getYear() + ".";
            case "what is the date", "what is today's date", "what is the date today", "what date is it", "what date is it today", "today's date" ->
                    "Today is " + format(now,"EEEE, MMMM d, uuuu",Locale.ENGLISH) + ".";
            case "what day is it", "what day is it today", "what day is today", "what day of the week is it" ->
                    "Today is " + format(now,"EEEE",Locale.ENGLISH) + ".";
            case "what time is it", "what time is it now", "what is the current time", "what is the time" ->
                    "It’s " + format(now,"HH:mm",Locale.ENGLISH) + " (" + now.getZone() + ").";
            default -> null;
        };
    }

    private static String format(ZonedDateTime now, String pattern, Locale locale) {
        return now.format(DateTimeFormatter.ofPattern(pattern,locale));
    }
}
