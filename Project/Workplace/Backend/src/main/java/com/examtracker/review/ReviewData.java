package com.examtracker.review;

import com.examtracker.exam.session.SessionData;
import com.examtracker.parser.ParsedBatch.Entry;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.List;

public final class ReviewData {
    private ReviewData() {}

    public enum Kind { FIRST_BATCH, BULK_MISSING, ANOMALY, CONFLICT, MISSING, MANUAL_CHECK }
    public enum State { PENDING, COMPLETED, CANCELLED }
    public enum Action { APPROVE, REJECT, CORRECT, DEFER }

    public record Task(long id, Kind kind, Long verificationId, Long batchId, Long stagingId, Long sessionId,
                       long businessVersion, String reason, State status, long version, Instant createdAt,
                       Instant updatedAt, Long resolvedBy, Instant resolvedAt, String result, String summary) {}
    public record Row(long id, Entry data, boolean valid) {}
    public record Preview(Task task, Batch batch, List<Row> rows, SessionData.Detail current, List<Long> missingSessionIds,
                          boolean detailsExpired) {}
    public record Decision(@NotNull @PositiveOrZero Long version, @NotNull @PositiveOrZero Long businessVersion,
                           @NotNull Action action, @Size(max=64) String archiveTimezone,
                           @Valid SessionData.Input correction, @Positive Long targetSessionId) {}

    public record Batch(long id, long taskId, long planId, long sourceId, long countryId, long typeId,
                 String hash, long permissionId, long verificationId, String state, String timezone,
                 String url, Instant observedAt, int total, int valid, long version, String handling, int removedRows) {}
    record NewTask(Kind kind, String key, String hash, Long verificationId, Long batchId, Long stagingId,
                   Long sessionId, long businessVersion, String reason) {}
    record Stored(long id, String data, String validation) {}
    record Citation(long sessionId, long version, int misses) {}
    record Limits(int percent, int minimum, int absolute) {
        boolean freezes(int base, int missing, int received) {
            return base > 0 && (received == 0 || missing >= absolute
                    || missing >= minimum && 100L * missing >= (long) percent * base);
        }
    }
}
