package com.examtracker.collector.staging;

import com.examtracker.collector.CollectionProcessor.Checkpoint;
import com.examtracker.datasource.SourceData.Permit;
import com.examtracker.parser.ParsedBatch;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.util.ArrayList;

import static com.examtracker.collector.CollectionProcessor.Phase.*;

@Service
@RequiredArgsConstructor
class BatchWriter {
    private final StagingMapper db;
    private final ObjectMapper json;
    private final Clock clock;

    @Transactional
    public void recover() {
        var now = clock.instant();
        db.restoreValidated(now);
        db.isolateInterrupted(now);
    }

    @Transactional
    public void save(long taskId, Permit permit, ParsedBatch batch, Checkpoint checkpoint) {
        checkpoint.enter(STAGING);
        if (db.batch(taskId) != null) throw new IllegalStateException("Task already staged");
        var now = clock.instant();
        if (db.begin(taskId, permit, batch.rows().size(), batch.validCount(), now) != 1)
            throw new IllegalStateException("No matching collection task");
        long id = db.batch(taskId);
        var chunk = new ArrayList<StagingMapper.Row>();
        int ordinal = 0;
        for (var entry : batch.rows()) {
            chunk.add(new StagingMapper.Row(++ordinal, entry, json.writeValueAsString(entry),
                    entry.valid() ? "VALID" : "REVIEW_REQUIRED", json.writeValueAsString(entry.issues())));
            if (chunk.size() == 50 || ordinal == batch.rows().size()) {
                if (db.append(id, chunk, now) != chunk.size()) throw new IllegalStateException("Incomplete insert");
                chunk.clear();
            }
        }
        checkpoint.enter(VALIDATING);
        if (db.finish(id, batch.failure(), clock.instant()) != 1)
            throw new IllegalStateException("Staging counts do not match");
    }
}
