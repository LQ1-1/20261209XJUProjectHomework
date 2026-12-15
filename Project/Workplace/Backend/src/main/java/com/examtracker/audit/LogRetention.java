package com.examtracker.audit;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.core.rolling.RollingFileAppender;
import ch.qos.logback.core.rolling.TimeBasedRollingPolicy;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
class LogRetention {
    private final RetentionMapper db;

    @EventListener(ApplicationReadyEvent.class)
    public void load() { apply(db.policy()); }

    @TransactionalEventListener
    public void apply(RetentionPolicy policy) {
        var context = (LoggerContext)LoggerFactory.getILoggerFactory();
        update(context,"APPLICATION",policy.applicationDays());
        update(context,"ERROR",policy.errorDays());
    }

    private void update(LoggerContext context, String name, int days) {
        var root = context.getLogger(Logger.ROOT_LOGGER_NAME);
        if (root.getAppender(name) instanceof RollingFileAppender<?> file
                && file.getRollingPolicy() instanceof TimeBasedRollingPolicy<?> rolling) {
            rolling.setMaxHistory(days);
            rolling.getTimeBasedFileNamingAndTriggeringPolicy().getArchiveRemover().setMaxHistory(days);
        }
    }
}
