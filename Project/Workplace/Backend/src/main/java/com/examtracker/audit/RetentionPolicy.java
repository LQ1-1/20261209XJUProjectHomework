package com.examtracker.audit;

import jakarta.validation.constraints.*;

public record RetentionPolicy(
        @Min(1) @Max(36500) int publishedDays, @Min(1) @Max(36500) int rejectedDays,
        @Min(1) @Max(36500) int batchDays, @Min(1) @Max(36500) int collectionDays,
        @Min(1) @Max(36500) int scheduleDays, @Min(1) @Max(36500) int loginDays,
        @Min(1) @Max(36500) int operationDays, @Min(1) @Max(36500) int applicationDays,
        @Min(1) @Max(36500) int errorDays, @NotBlank String scheduleZone,
        @NotBlank String displayZone, @Min(1) @Max(36500) int manualIntervalDays,
        @NotNull @PositiveOrZero Long version) {}
