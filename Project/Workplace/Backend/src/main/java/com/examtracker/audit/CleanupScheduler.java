package com.examtracker.audit;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnWebApplication
@RequiredArgsConstructor
class CleanupScheduler {
    private final CleanupService cleanup;

    @Scheduled(initialDelay=60000, fixedDelay=60000)
    void check() { cleanup.daily(); }
}
