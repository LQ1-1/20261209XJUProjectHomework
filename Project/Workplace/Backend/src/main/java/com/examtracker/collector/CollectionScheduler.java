package com.examtracker.collector;

import jakarta.annotation.PreDestroy;
import com.examtracker.audit.AuditService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;

@Component
@ConditionalOnWebApplication
@RequiredArgsConstructor
@Slf4j
class CollectionScheduler {
    private final DispatchMapper db;
    private final AuditService audit;
    private final DispatchService service;
    private final CollectionWorker worker;
    private final ObjectProvider<CollectionProcessor> processors;
    private final ThreadPoolTaskScheduler timer = new ThreadPoolTaskScheduler();
    private final ThreadPoolTaskExecutor pool = new ThreadPoolTaskExecutor();
    private volatile CollectionProcessor processor;
    @Value("${examtracker.collection.enabled:true}")
    private boolean enabled = true;

    @Order(0)
    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!enabled) return;
        service.recover();
        var installed = processors.getIfAvailable();
        if (installed == null) return;
        installed.recover();
        int size = Math.clamp(db.setting("concurrency"), 1, 10);
        pool.setCorePoolSize(size);
        pool.setMaxPoolSize(size);
        pool.setQueueCapacity(Math.max(0, db.setting("queue_capacity")));
        pool.setThreadNamePrefix("collection-worker-");
        pool.setAwaitTerminationSeconds(10);
        pool.initialize();
        timer.setThreadNamePrefix("collection-scan-");
        timer.initialize();
        processor = installed;
        timer.scheduleWithFixedDelay(this::scan, Duration.ofSeconds(Math.max(1, db.setting("scan_seconds"))));
    }

    boolean ready() { return processor != null; }

    void scan() {
        audit.scheduled("COLLECTION_SCAN", this::dispatchDue);
    }

    private int dispatchDue() {
        int submitted = 0;
        for (long id : db.due(service.now())) {
            try {
                service.schedule(id);
                submitted++;
            } catch (ResponseStatusException unavailable) {
                db.stop(id, "PERMIT_CHANGED");
            }
        }
        for (int i = 0; i < pool.getCorePoolSize(); i++) wake();
        return submitted;
    }

    // Queue work signals only. Actual tasks stay in MySQL until a worker is available.
    @TransactionalEventListener(DispatchMapper.Task.class)
    public void wake() {
        var handler = processor;
        if (handler == null) return;
        try {
            pool.execute(() -> {
                try {
                    while (!Thread.currentThread().isInterrupted() && worker.runOne(handler)) {
                        // Pick the current highest priority after each completed request.
                    }
                } catch (RuntimeException failed) {
                    log.warn("Collection dispatch interrupted. Pending tasks remain in MySQL.");
                }
            });
        } catch (TaskRejectedException full) {
            log.debug("Collection executor full. Pending tasks remain in MySQL.");
        }
    }

    @PreDestroy
    void close() {
        if (processor != null) {
            processor = null;
            timer.shutdown();
            pool.shutdown();
        }
    }
}
