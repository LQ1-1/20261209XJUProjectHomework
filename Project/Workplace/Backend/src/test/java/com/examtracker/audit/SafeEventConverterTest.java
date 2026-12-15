package com.examtracker.audit;

import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxy;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SafeEventConverterTest {
    private final SafeEventConverter converter = new SafeEventConverter();

    @Test
    void suppressesUntrustedArgumentsAndExceptionMessagesButKeepsFailureLocation() {
        var event = new LoggingEvent();
        event.setLoggerName("org.springframework.web");
        event.setMessage("Binding error with value {}");
        event.setArgumentArray(new Object[]{"sensitive-form-value"});
        assertThat(converter.convert(event)).doesNotContain("sensitive-form-value");
        event.setThrowableProxy(new ThrowableProxy(new IllegalStateException("sensitive-form-value",
                new IllegalArgumentException("sensitive-cause"))));
        assertThat(converter.convert(event)).contains("IllegalStateException","IllegalArgumentException",
                "SafeEventConverterTest").doesNotContain("sensitive-form-value","sensitive-cause");
    }

    @Test
    void keepsOnlyKnownApplicationDiagnostics() {
        var event = new LoggingEvent();
        event.setLoggerName("com.examtracker.collector.CollectionWorker");
        event.setMessage("Local processing interrupted for collection task {}");
        event.setArgumentArray(new Object[]{42L});
        assertThat(converter.convert(event)).endsWith("task 42");
        event = new LoggingEvent();
        event.setLoggerName("com.examtracker.collector.CollectionWorker");
        event.setMessage("Unexpected response: private-body");
        assertThat(converter.convert(event)).doesNotContain("private-body");
    }
}
