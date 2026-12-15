package com.examtracker.review;

import com.examtracker.collector.CollectionProcessor.BatchReady;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.context.event.EventListener;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.core.annotation.Order;
import java.time.Clock;

@Component
@ConditionalOnWebApplication
@RequiredArgsConstructor
@Slf4j
class ReviewIntake {
    private final ReviewMapper db;
    private final Clock clock;
    private final ReviewService reviews;

    @TransactionalEventListener
    public void completed(BatchReady event) { process(event.taskId()); }

    // Crash between the two commits leaves NEW in MySQL. Never reissue an external request.
    @EventListener(ApplicationReadyEvent.class)
    @Order(100)
    @Scheduled(initialDelay = 60000, fixedDelay = 60000)
    public void reconcile() {
        db.verifyCommits(clock.instant());
        db.cancelUnavailable(clock.instant());
        db.unprocessed().forEach(this::process);
    }

    @Scheduled(initialDelay = 30000, fixedDelay = 3600000)
    public void manualChecks() { reviews.manualChecks(); }

    private void process(long taskId) {
        try {
            reviews.process(taskId);
        } catch (RuntimeException failure) {
            log.warn("Review intake deferred for task {} ({})",taskId,failure.getClass().getSimpleName());
        }
    }
}
