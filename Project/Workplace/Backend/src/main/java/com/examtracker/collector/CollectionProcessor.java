package com.examtracker.collector;

import java.util.List;
import com.examtracker.datasource.SourceData.Outcome;
import com.examtracker.datasource.SourceData.Permit;

// B07 supplies this bean. Processing never initiates a network request.
// Call checkpoint before each local write, in the same transaction as the write.
public interface CollectionProcessor {
    record BatchReady(long taskId) {}
    enum Failure { GOETHE_NO_SCHEDULE, UNRESOLVED_LOCATION }
    record Result(Outcome outcome, Failure failure) {
        public Result(Outcome outcome) { this(outcome, null); }
        public Result(Failure failure) { this(Outcome.FAILED, failure); }
    }

    enum Phase { STAGING, VALIDATING, PUBLISHING, FINISHED }

    interface Checkpoint {
        void enter(Phase phase);
    }

    // Local restart reconciliation only. Never refetch a response.
    default void recover() {}

    // Legacy processors only report an outcome. Diagnostics must be codes, never fetched content.
    default Result processWithDetails(long taskId, Permit permit, List<byte[]> pages, Checkpoint checkpoint) {
        return new Result(process(taskId, permit, pages, checkpoint));
    }

    Outcome process(long taskId, Permit permit, List<byte[]> pages, Checkpoint checkpoint);
}
