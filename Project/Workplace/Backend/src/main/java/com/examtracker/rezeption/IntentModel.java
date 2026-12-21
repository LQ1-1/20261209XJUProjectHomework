package com.examtracker.rezeption;

public interface IntentModel {
    enum Action { EXAMS, CENTERS, FOLLOW, RESET, OUT_OF_SCOPE }
    enum DateKind { EXAM, REGISTRATION, AMBIGUOUS, CLEAR, KEEP }
    record Intent(Action action, String exam, String level, String country, String city, String center,
                  DateKind dateKind, String period, String language) {}

    Intent extract(String message, String pending);

    class Failure extends RuntimeException {
        final int status;
        final String code;
        public Failure(int status, String code) {
            super(code);
            this.status = status;
            this.code = code;
        }
    }
}
