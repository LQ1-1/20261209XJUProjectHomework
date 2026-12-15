package com.examtracker.audit;

import org.apache.ibatis.annotations.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Mapper
interface RetentionMapper {
    @Select("""
        SELECT published_days,rejected_days,batch_days,collection_days,schedule_days,login_days,operation_days,
               application_days,error_days,schedule_zone,
               (SELECT setting_value FROM system_setting WHERE setting_key='admin.display_timezone') AS display_zone,
               (SELECT setting_value FROM system_setting WHERE setting_key='review.manual_interval_days') AS manual_days,
               version FROM retention_policy WHERE id=1
        """)
    RetentionPolicy policy();

    @Update("""
        UPDATE retention_policy SET published_days=#{p.publishedDays},rejected_days=#{p.rejectedDays},
            batch_days=#{p.batchDays},collection_days=#{p.collectionDays},schedule_days=#{p.scheduleDays},
            login_days=#{p.loginDays},operation_days=#{p.operationDays},application_days=#{p.applicationDays},
            error_days=#{p.errorDays},schedule_zone=#{p.scheduleZone},updated_by=#{actor},
            updated_at=#{now},version=version+1 WHERE id=1 AND version=#{p.version}
        """)
    int configure(RetentionPolicy p, long actor, Instant now);

    @Update("""
        UPDATE system_setting SET setting_value=#{value},updated_at=#{now},version=version+1 WHERE setting_key=#{key}
        """)
    int setting(String key, String value, Instant now);

    @Select("SELECT id,staging_limit_days,version FROM source_plan WHERE id=#{id}")
    RetentionService.SourceLimit source(long id);

    @Update("""
        UPDATE source_plan SET staging_limit_days=#{days},updated_by=#{actor},updated_at=#{now},version=version+1
        WHERE id=#{id} AND version=#{version}
        """)
    int sourceLimit(long id, Integer days, long version, long actor, Instant now);

    @Update("""
        UPDATE retention_policy SET last_cleanup_date=#{date}
        WHERE id=1 AND (last_cleanup_date IS NULL OR last_cleanup_date<#{date}) AND version=#{version}
        """)
    int claim(LocalDate date, long version);

    // A source-specific storage deadline supersedes the normal protection of pending data.
    // Ordinary retention starts after the last decision, not when the sample was received.
    @Select("""
        SELECT b.id FROM collection_batch b
        JOIN source_plan p ON p.id=b.plan_id JOIN collection_task t ON t.id=b.task_id
        WHERE b.purged_at IS NULL AND t.active_slot IS NULL AND (
          (p.staging_limit_days IS NOT NULL AND TIMESTAMPADD(DAY,p.staging_limit_days,b.created_at)<=#{now})
          OR (t.status<>'INTERRUPTED' AND (b.status='QUARANTINED' OR b.handling<>'NEW'
                  OR t.status IN ('FAILED','CANCELLED'))
            AND NOT EXISTS(SELECT 1 FROM review_task r WHERE r.batch_id=b.id AND r.status='PENDING')
            AND TIMESTAMPADD(DAY,
              IF(b.handling='APPLIED' AND b.status='READY' AND t.status='SUCCESS'
                 AND NOT EXISTS(SELECT 1 FROM review_task r WHERE r.batch_id=b.id AND r.result='REJECT'),
                 #{policy.publishedDays},#{policy.rejectedDays}),
              GREATEST(b.updated_at, t.finished_at, COALESCE(
                 (SELECT MAX(r.resolved_at) FROM review_task r WHERE r.batch_id=b.id),b.updated_at)))<=#{now}))
        ORDER BY b.id LIMIT 20 FOR UPDATE SKIP LOCKED
        """)
    List<Long> expired(RetentionPolicy policy, Instant now);

    @Update("""
        UPDATE review_task SET status='CANCELLED',result='STORAGE_EXPIRED',version=version+1,
               updated_at=#{now},resolved_at=#{now} WHERE batch_id=#{id} AND status='PENDING'
        """)
    int cancel(long id, Instant now);

    @Delete("DELETE FROM exam_staging WHERE batch_id=#{id}")
    int removeRows(long id);

    @Update("""
        UPDATE collection_batch SET purged_at=#{now},removed_rows=record_count,
            handling=IF(handling IN ('NEW','WAITING'),'REJECTED',handling),version=version+1
        WHERE id=#{id} AND purged_at IS NULL
        """)
    int purge(long id, Instant now);

    @Delete("""
        DELETE FROM collection_batch WHERE purged_at IS NOT NULL AND created_at<=#{cutoff}
          AND NOT EXISTS(SELECT 1 FROM review_task r WHERE r.batch_id=collection_batch.id AND r.status='PENDING')
          AND NOT EXISTS(SELECT 1 FROM collection_task t WHERE t.id=collection_batch.task_id
                         AND t.status IN ('PENDING','RUNNING','INTERRUPTED'))
        ORDER BY id LIMIT 200
        """)
    int removeBatches(Instant cutoff);

    @Update("""
        UPDATE collection_task SET log_retired=TRUE,http_status=NULL,actor_id=NULL
        WHERE NOT log_retired AND active_slot IS NULL AND finished_at<=#{cutoff}
        ORDER BY id LIMIT 500
        """)
    int retireLogs(Instant cutoff);

    @Delete("""
        DELETE FROM collection_task WHERE log_retired AND active_slot IS NULL AND status<>'INTERRUPTED'
          AND NOT EXISTS(SELECT 1 FROM collection_batch b WHERE b.task_id=collection_task.id)
        ORDER BY id LIMIT 500
        """)
    int removeTasks();

    @Delete("""
        DELETE FROM operation_log WHERE category=#{category} AND created_at<=#{cutoff} ORDER BY id LIMIT 500
        """)
    int removeOperations(String category, Instant cutoff);

    @Delete("DELETE FROM scheduled_task_log WHERE created_at<=#{cutoff} ORDER BY id LIMIT 500")
    int removeSchedules(Instant cutoff);
}
