package com.examtracker.audit;

import ch.qos.logback.classic.pattern.ClassicConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

import java.util.Set;

/** Framework diagnostics may contain binding values, SQL parameters, URLs or response excerpts. */
public final class SafeEventConverter extends ClassicConverter {
    private static final Set<String> MESSAGES = Set.of(
            "rezeption id={} kind={} ms={}",
            "rezeption id={} error={} ms={}",
            "{} source template updates await administrator review",
            "Collection dispatch interrupted. Pending tasks remain in MySQL.",
            "Collection executor full. Pending tasks remain in MySQL.",
            "Review intake deferred for task {} ({})",
            "Local processing interrupted for collection task {}");

    @Override
    public String convert(ILoggingEvent event) {
        var error = event.getThrowableProxy();
        if (error != null) {
            var result = new StringBuilder();
            for (int depth=0; error!=null && depth<6; depth++,error=error.getCause()) {
                if (depth>0) result.append(" caused by ");
                result.append(error.getClassName());
                var frames = error.getStackTraceElementProxyArray();
                if (frames!=null && frames.length>0) result.append(' ').append(frames[0]);
            }
            return result.toString();
        }
        if (event.getLoggerName().startsWith("com.examtracker.") && event.getMessage()!=null) {
            if (MESSAGES.contains(event.getMessage())) return event.getFormattedMessage();
            if (event.getMessage().startsWith("Started ")) return "Application started";
            if (event.getMessage().startsWith("Starting ")) return "Application starting";
        }
        return "Diagnostic details suppressed";
    }
}
