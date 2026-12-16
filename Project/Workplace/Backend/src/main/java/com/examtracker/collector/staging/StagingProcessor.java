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
        var batch = parser.parsePages(permit.countryId(), permit.typeId(), permit.settings(), pages);
        if (permit.purpose() == Purpose.ONLINE_TEST) {
            if (!batch.rows().isEmpty() && batch.validCount() == 0) return Outcome.FAILED;
        } else {
            writer.save(taskId, permit, batch, checkpoint);
        }
        return batch.outcome();
    }
}
