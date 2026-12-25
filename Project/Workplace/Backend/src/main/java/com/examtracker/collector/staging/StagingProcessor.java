package com.examtracker.collector.staging;

import java.util.List;
import com.examtracker.collector.CollectionProcessor;
import com.examtracker.datasource.SourceData.*;
import com.examtracker.parser.ScheduleParser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class StagingProcessor implements CollectionProcessor {
    private final ScheduleParser parser;
    private final BatchWriter writer;

    @Override
    public void recover() { writer.recover(); }

    @Override
    public Outcome process(long taskId, Permit permit, List<byte[]> pages, Checkpoint checkpoint) {
        return processWithDetails(taskId, permit, pages, checkpoint).outcome();
    }

    @Override
    public Result processWithDetails(long taskId, Permit permit, List<byte[]> pages, Checkpoint checkpoint) {
        var batch = parser.parsePages(permit.countryId(), permit.typeId(), permit.settings(), pages);
        if (permit.purpose() == Purpose.ONLINE_TEST) {
            if (!batch.rows().isEmpty() && batch.validCount() == 0) {
                if (batch.complete() && batch.rows().stream().allMatch(r ->
                        r.issues().contains("UNKNOWN_CITY") || r.issues().contains("UNKNOWN_CENTER")))
                    return new Result(Failure.UNRESOLVED_LOCATION);
                return new Result(Outcome.FAILED);
            }
        } else {
            writer.save(taskId, permit, batch, checkpoint);
        }
        if (Failure.GOETHE_NO_SCHEDULE.name().equals(batch.failure())) return new Result(Failure.GOETHE_NO_SCHEDULE);
        return new Result(batch.outcome());
    }
}
