package com.examtracker.collector;

import java.util.List;
import com.examtracker.datasource.SourceData.Outcome;
import com.examtracker.datasource.SourceData.Permit;

// B07 supplies this bean. Processing never initiates a network request.
// Call checkpoint before each local write, in the same transaction as the write.
public interface CollectionProcessor {
    record BatchReady(long taskId) {}

    enum Phase { STAGING, VALIDATING, PUBLISHING, FINISHED }

    interface Checkpoint {
        void enter(Phase phase);
    }

    // Local restart reconciliation only. Never refetch a response.
    default void recover() {}

    Outcome process(long taskId, Permit permit, List<byte[]> pages, Checkpoint checkpoint);
}
