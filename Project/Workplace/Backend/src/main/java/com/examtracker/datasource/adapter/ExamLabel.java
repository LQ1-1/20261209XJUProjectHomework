package com.examtracker.datasource.adapter;

import java.util.Set;
import java.util.regex.Pattern;

/** Opt-in mappings for a structured exam column. Never infer an exam from the page URL. */
public record ExamLabel(String name, String level) {
    private static final Set<String> IELTS_TYPES = Set.of("IELTS Academic", "IELTS General Training");
    private static final Pattern CERTIFICATE = Pattern.compile("Goethe-Zertifikat ([ABC][12])");

    public enum Mode {
        EXACT, IELTS, GOETHE;

        public boolean supports(String brand, String type) {
            return switch (this) {
                case EXACT -> true;
                case IELTS -> brand.equals("IELTS") && IELTS_TYPES.contains(type);
                case GOETHE -> brand.equals("Goethe") && type.equals("Goethe-Zertifikat");
            };
        }

        // An unfamiliar label could be a changed page structure, never proof of an empty schedule.
        public ExamLabel read(String text) {
            return switch (this) {
                case EXACT -> new ExamLabel(text, null);
                case IELTS -> {
                    String name = IELTS_TYPES.contains(text) ? text : "IELTS " + text;
                    yield IELTS_TYPES.contains(name) ? new ExamLabel(name, null) : null;
                }
                case GOETHE -> {
                    var match = CERTIFICATE.matcher(text);
                    yield match.matches() ? new ExamLabel("Goethe-Zertifikat", match.group(1)) : null;
                }
            };
        }
    }
}
