package com.examtracker.rezeption;

import java.util.regex.Pattern;

// Shortcuts keep well-defined requests to one inference. Other topics are classified by the model.
final class SearchRouting {
    private SearchRouting() {}

    private static final Pattern SEARCH = Pattern.compile(
            "报名|考点|场次|考位|考场|考次|通过率|哪天能考|考试日期|考试时间|重新查|移除日期限制|"
            + "查(?:一下)?\\s*(?:goethe|ielts|toefl|telc|testdaf|topik|雅思|托福|歌德|考试)|"
            + "\\b(exam dates?|exam sessions?|test cent(?:er|re)s?|registration|seats?|pass rates?|reset|start over|remove date filters)\\b",
            Pattern.CASE_INSENSITIVE);

    static boolean isSearch(IntentModel.Turn turn) {
        String text = turn.message(), pending = turn.pending();
        return SEARCH.matcher(text).find() || IntentHints.selection(text,pending) != null
                || text.matches("(?i)[abc][12]|goethe(?:-zertifikat)?|ielts(?: academic| general training)?|toefl|telc|testdaf|topik|雅思|托福|歌德证书")
                || (turn.activeSearch() && text.matches("(?i)(?:今天|下周|下个?月|today|next week|next month)[？?]?"))
                || (("CENTER".equals(pending) || "CITY".equals(pending)) && text.matches(".+ · .+ #\\d+"));
    }
}
