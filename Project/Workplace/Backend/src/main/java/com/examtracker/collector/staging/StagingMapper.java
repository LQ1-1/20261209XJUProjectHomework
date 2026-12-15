package com.examtracker.collector.staging;

import com.examtracker.datasource.SourceData.Permit;
import com.examtracker.parser.ParsedBatch.Entry;
import org.apache.ibatis.annotations.*;

import java.time.Instant;
import java.util.List;

@Mapper
interface StagingMapper {
    record Row(int ordinal, Entry entry, String data, String status, String issues) {}

    @Insert("""
        INSERT INTO collection_batch(task_id,plan_id,source_id,country_id,type_id,parser_config_hash,
                                     record_count,valid_count,issue_count,created_at,updated_at,observed_at)
        SELECT t.id,t.plan_id,#{p.sourceId},#{p.countryId},#{p.typeId},t.config_hash,
               #{total},#{valid},#{total}-#{valid},#{now},#{now},
               IF(t.request_id IS NULL,r.last_success_at,#{now})
        FROM collection_task t LEFT JOIN source_request_state r ON r.normalized_url_hash=t.normalized_url_hash
        WHERE t.id=#{task} AND t.plan_id=#{p.planId} AND t.config_hash=#{p.hash}
          AND t.permission_id=#{p.permissionId} AND t.status='RUNNING' AND t.phase='STAGING'
          AND t.purpose='COLLECTION'
        """)
    int begin(long task, Permit p, int total, int valid, Instant now);

    @Select("SELECT id FROM collection_batch WHERE task_id=#{task}")
    Long batch(long task);

    @Insert("""
        <script>
        INSERT INTO exam_staging(batch_id,row_number_in_batch,exam_name,exam_date_start,exam_date_end,city_name,
                                 normalized_data,validation_status,issues,created_at) VALUES
        <foreach collection="rows" item="r" separator=",">
          (#{id},#{r.ordinal},#{r.entry.examName},#{r.entry.examDateStart},#{r.entry.examDateEnd},#{r.entry.cityName},
           #{r.data},#{r.status},#{r.issues},#{now})
        </foreach>
        </script>
        """)
    int append(long id, List<Row> rows, Instant now);

    @Update("""
        UPDATE collection_batch b SET b.status=IF(#{reason} IS NULL,'READY','QUARANTINED'),
            b.complete=(#{reason} IS NULL),b.reason=#{reason},b.updated_at=#{now},b.version=b.version+1
        WHERE b.id=#{id} AND b.status='STAGING'
          AND b.record_count=(SELECT COUNT(*) FROM exam_staging WHERE batch_id=b.id)
          AND b.valid_count=(SELECT COUNT(*) FROM exam_staging WHERE batch_id=b.id AND validation_status='VALID')
        """)
    int finish(long id, String reason, Instant now);

    // Only a fully committed, still authorized local batch can complete an interrupted validation.
    @Update("""
        UPDATE collection_task t JOIN collection_batch b ON b.task_id=t.id
        JOIN source_plan p ON p.id=b.plan_id AND p.id=t.plan_id AND p.source_id=b.source_id
        JOIN collection_scope s ON s.id=p.scope_id AND s.country_id=b.country_id AND s.type_id=b.type_id
        JOIN country c ON c.id=s.country_id JOIN exam_type e ON e.id=s.type_id
        JOIN exam_brand brand ON brand.id=e.brand_id JOIN exam_language lang ON lang.id=e.language_id
        JOIN source_permission r ON r.id=p.live_permission_id AND r.id=t.permission_id AND r.plan_id=p.id
        SET t.status='SUCCESS',t.phase='FINISHED',t.reason='RECOVERED_LOCAL',t.finished_at=#{now}
        WHERE t.status='INTERRUPTED' AND t.phase='VALIDATING' AND t.purpose='COLLECTION'
          AND b.status='READY' AND b.purged_at IS NULL AND b.complete AND b.parser_config_hash=p.live_hash AND t.config_hash=p.live_hash
          AND p.enabled AND s.enabled AND c.enabled AND e.enabled AND brand.enabled AND lang.enabled
          AND r.allow_access AND r.allow_extract AND r.allow_storage AND r.allow_display AND r.revoked_at IS NULL
          AND (r.expires_at IS NULL OR r.expires_at>#{now}) AND s.interval_days>=r.minimum_days
          AND b.record_count-b.removed_rows=(SELECT COUNT(*) FROM exam_staging WHERE batch_id=b.id)
          AND b.valid_count-b.removed_rows=(SELECT COUNT(*) FROM exam_staging WHERE batch_id=b.id AND validation_status='VALID')
        """)
    int restoreValidated(Instant now);

    @Update("""
        UPDATE collection_batch b JOIN collection_task t ON b.task_id=t.id
        SET b.complete=FALSE,b.status='QUARANTINED',b.reason='INTERRUPTED_OR_INCOMPLETE',
            b.version=b.version+1,b.updated_at=#{now}
        WHERE b.status='STAGING' OR (b.status='READY' AND b.purged_at IS NULL AND
           (t.status IN ('FAILED','CANCELLED') OR t.status='INTERRUPTED' AND t.phase IN ('STAGING','VALIDATING')
            OR b.record_count-b.removed_rows<>(SELECT COUNT(*) FROM exam_staging WHERE batch_id=b.id)))
        """)
    int isolateInterrupted(Instant now);
}
