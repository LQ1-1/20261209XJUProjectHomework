package com.examtracker.rezeption;

import java.util.Locale;
import java.util.regex.Pattern;
import static com.examtracker.rezeption.IntentModel.*;

// Keep explicit choices independent of model guesses. Conditions still validates against the catalog.
final class IntentHints {
    private IntentHints() {}

    static Intent selection(String message, String pending) {
        if (("LEVEL".equals(pending) || "TYPE".equals(pending))
                && message.matches("(?i)都可以|不限|either|any(?: level| type)?"))
            return follow("", DateKind.KEEP);
        if ("LEVEL".equals(pending) && message.matches("[AaBbCc][12]"))
            return follow(message.toUpperCase(Locale.ROOT), DateKind.KEEP);
        if ("DATE".equals(pending)) {
            if (message.equals("考试日期") || message.equalsIgnoreCase("Exam dates"))
                return follow("", DateKind.EXAM);
            if (message.equals("报名开始日期") || message.equalsIgnoreCase("Registration opening dates"))
                return follow("", DateKind.REGISTRATION);
        }
        return null;
    }

    private static Intent follow(String level, DateKind kind) {
        return new Intent(Action.FOLLOW,"",level,"","","",kind,"","");
    }

    private static final Pattern EXAM_ONLY = Pattern.compile("(?:goethe(?:-zertifikat)?|ielts(?: academic| general training)?|雅思)(?: *[abc][12])?");
    private static final Pattern ENGLISH = Pattern.compile("\\b(?:in|when|where|exams?|centres?|centers?|next|dates?|registration)\\b");
    private static final Pattern HAN = Pattern.compile("\\p{IsHan}");
    private static final Pattern EXAM = Pattern.compile("考试日期|考试时间|哪天能考|哪天考试|\\bexam dates?\\b");
    private static final Pattern OPENING = Pattern.compile("开放报名|开始报名|报名开始|何时报名|报名开放|\\bregistration opens?\\b|\\bregistration opening\\b");
    private static final Pattern TODAY = Pattern.compile("今天|今日|当天|今早|今晚|\\btoday\\b|\\btonight\\b");
    private static final Pattern SCHEDULE = Pattern.compile("安排|\\bschedule\\b");
    private static final Pattern CENTERS = Pattern.compile("考点|考试中心|\\bcent(?:er|re)s?\\b");
    private static final Pattern OUTSIDE = Pattern.compile("通过率|报名截止|剩余考位|\\bpass rates?\\b|\\bregistration deadlines?\\b");

    static Intent refine(String message, Intent i) {
        String text = message.toLowerCase(Locale.ROOT);
        if (EXAM_ONLY.matcher(text).matches())
            return new Intent(Action.FOLLOW,i.exam(),i.level(),"","","",DateKind.KEEP,"","");

        Action action = i.action();
        DateKind kind = i.dateKind();
        // Gemma sometimes emits TODAY as the default for an omitted period.
        String period = "TODAY".equals(i.period()) && !TODAY.matcher(text).find() ? "" : i.period();
        boolean exam = EXAM.matcher(text).find();
        boolean opening = OPENING.matcher(text).find();
        if (OUTSIDE.matcher(text).find()) action = Action.OUT_OF_SCOPE;
        if (action != Action.OUT_OF_SCOPE && kind != DateKind.CLEAR) {
            if (exam && opening) kind = DateKind.AMBIGUOUS;
            else if (opening) kind = DateKind.REGISTRATION;
            else if (exam) kind = DateKind.EXAM;
            else if (!period.isBlank() && SCHEDULE.matcher(text).find()) kind = DateKind.AMBIGUOUS;

            if (action == Action.RESET && (exam || opening)) action = Action.EXAMS;
            if (action == Action.EXAMS && !exam && !opening && period.isEmpty()
                    && i.center().isBlank() && CENTERS.matcher(text).find())
                action = Action.CENTERS;
        }
        String language = HAN.matcher(text).find() ? "zh-CN" : ENGLISH.matcher(text).find() ? "en" : i.language();
        return new Intent(action,i.exam(),i.level(),i.country(),i.city(),i.center(),kind,period,language);
    }
}
