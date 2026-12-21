package com.examtracker.review;

import com.examtracker.parser.ParsedBatch.Entry;
import org.apache.ibatis.annotations.*;

import java.time.Instant;
import java.util.List;

import static com.examtracker.review.ReviewData.*;

@Mapper
interface ReviewMapper {
    String TASK = """
        SELECT id,kind,verification_id,batch_id,staging_id,session_id,business_version,reason,status,version,
               created_at,updated_at,resolved_by,resolved_at,result,NULL AS summary FROM review_task
        """;

    @Select(TASK + " WHERE id=#{id}")
    Task get(long id);

    @Select(TASK + " WHERE id=#{id} FOR UPDATE")
    Task lock(long id);

    @Select("""
        SELECT id,kind,verification_id,batch_id,staging_id,session_id,business_version,reason,status,version,
               created_at,updated_at,resolved_by,resolved_at,result,summary FROM supported_review
        WHERE status=#{state} AND (#{kind} IS NULL OR kind=#{kind})
        ORDER BY updated_at DESC,id DESC LIMIT #{size} OFFSET #{offset}
        """)
    List<Task> list(State state, Kind kind, int size, long offset);

    @Select("SELECT id FROM review_task WHERE pending_key=#{key} FOR UPDATE")
    Long pending(String key);

    @Select("""
        SELECT result='REJECT' AND content_hash=#{hash} FROM review_task
        WHERE subject_key=#{key} ORDER BY id DESC LIMIT 1
        """)
    Boolean rejected(String key, String hash);

    @Insert("""
        INSERT INTO review_task(kind,subject_key,content_hash,verification_id,batch_id,staging_id,
                                session_id,business_version,reason,created_at,updated_at)
        VALUES(#{t.kind},#{t.key},#{t.hash},#{t.verificationId},#{t.batchId},#{t.stagingId},
               #{t.sessionId},#{t.businessVersion},#{t.reason},#{now},#{now})
        ON DUPLICATE KEY UPDATE
          version=version+IF(content_hash<>#{t.hash} OR business_version<>#{t.businessVersion},1,0),
          updated_at=IF(content_hash<>#{t.hash} OR business_version<>#{t.businessVersion},#{now},updated_at),
          content_hash=#{t.hash},reason=#{t.reason},business_version=#{t.businessVersion},
          batch_id=#{t.batchId},staging_id=#{t.stagingId},session_id=#{t.sessionId}
        """)
    void queue(NewTask t, Instant now);

    @Update("""
        UPDATE review_task SET status=#{state},version=version+1,resolved_by=#{actor},result=#{result},
               resolved_at=#{now},updated_at=#{now}
        WHERE id=#{id} AND version=#{version} AND status='PENDING'
        """)
    int resolve(long id, long version, State state, String result, Long actor, Instant now);

    @Update("""
        UPDATE review_task SET status='CANCELLED',version=version+1,result=#{reason},updated_at=#{now},resolved_at=#{now}
        WHERE pending_key=#{key}
        """)
    void cancel(String key, String reason, Instant now);

    @Select("""
        SELECT b.id,b.task_id,b.plan_id,b.source_id,b.country_id,b.type_id,b.parser_config_hash,
               t.permission_id,v.id AS verification_id,v.state,v.archive_timezone,d.source_url,COALESCE(b.observed_at,b.created_at) AS observed_at,
               b.record_count,b.valid_count,b.version,b.handling,b.removed_rows
        FROM reviewable_batch b JOIN collection_task t ON t.id=b.task_id
        JOIN data_source d ON d.id=b.source_id
        JOIN source_verification v ON v.source_id=b.source_id AND v.country_id=b.country_id
            AND v.parser_config_hash=b.parser_config_hash
        WHERE b.task_id=#{taskId}
        """)
    Batch batch(long taskId);

    @Update("""
        UPDATE review_task r JOIN collection_batch b ON b.id=r.batch_id
        JOIN collection_task t ON t.id=b.task_id JOIN source_plan p ON p.id=b.plan_id
        JOIN collection_scope s ON s.id=p.scope_id JOIN source_permission g ON g.id=t.permission_id
        SET r.status='CANCELLED',r.result='SCOPE_CHANGED',r.updated_at=#{now},r.resolved_at=#{now},
            r.version=r.version+1
        WHERE r.status='PENDING' AND (NOT p.enabled OR NOT s.enabled OR p.live_hash<>b.parser_config_hash
            OR g.id<>p.live_permission_id OR g.revoked_at IS NOT NULL OR g.expires_at<=#{now}
            OR b.created_at<s.recheck_after)
        """)
    int cancelUnavailable(Instant now);

    @Select("SELECT task_id FROM collection_batch WHERE id=#{id}")
    Long taskId(long id);

    @Select("""
        SELECT b.id FROM collection_batch b JOIN source_plan p ON p.id=b.plan_id
        JOIN collection_scope s ON s.id=p.scope_id
        WHERE b.id=#{id} AND b.version=#{version} AND b.handling=#{handling} AND b.purged_at IS NULL
          AND (s.recheck_after IS NULL OR s.recheck_after<=b.created_at) FOR UPDATE
        """)
    Long lockBatch(Batch b);

    @Select("""
        SELECT b.task_id FROM reviewable_batch b
        JOIN source_plan p ON p.id=b.plan_id AND p.enabled AND p.live_hash=b.parser_config_hash
        JOIN collection_task t ON t.id=b.task_id AND t.permission_id=p.live_permission_id
        JOIN collection_scope s ON s.id=p.scope_id AND s.enabled
        JOIN source_permission r ON r.id=p.live_permission_id AND r.revoked_at IS NULL
        WHERE b.handling='NEW' AND (r.expires_at IS NULL OR r.expires_at>UTC_TIMESTAMP(3))
        ORDER BY b.id LIMIT 50
        """)
    List<Long> unprocessed();

    @Select("""
        SELECT EXISTS(SELECT 1 FROM reviewable_batch
          WHERE plan_id=#{planId} AND parser_config_hash=#{hash} AND id>#{id} AND valid_count>0)
        """)
    boolean newer(Batch b);

    @Update("UPDATE collection_batch SET handling=#{state},updated_at=#{now},version=version+1 WHERE id=#{id}")
    void handle(long id, String state, Instant now);

    @Delete("""
        <script>
        DELETE FROM exam_staging WHERE batch_id=#{batchId} AND validation_status='VALID'
          AND id IN <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
          AND NOT EXISTS(SELECT 1 FROM review_task r WHERE r.staging_id=exam_staging.id AND r.batch_id=#{batchId})
        </script>
        """)
    int discardDuplicates(long batchId, List<Long> ids);

    @Update("UPDATE collection_batch SET removed_rows=removed_rows+#{count} WHERE id=#{batchId}")
    void removed(long batchId, int count);

    @Select("""
        SELECT id,normalized_data,validation_status FROM exam_staging WHERE batch_id=#{id}
        ORDER BY row_number_in_batch
        """)
    List<Stored> rows(long id);

    @Update("""
        UPDATE source_verification SET state=#{state},archive_timezone=COALESCE(#{timezone},archive_timezone),
          version=version+1 WHERE id=#{id} AND state<>'APPROVED'
        """)
    int verification(long id, String state, String timezone);

    @Select("""
        SELECT COALESCE(p.missing_percent,(SELECT setting_value FROM system_setting WHERE setting_key='review.missing_percent')),
               COALESCE(p.missing_minimum,(SELECT setting_value FROM system_setting WHERE setting_key='review.missing_minimum')),
               COALESCE(p.missing_absolute,(SELECT setting_value FROM system_setting WHERE setting_key='review.missing_absolute'))
        FROM source_plan p WHERE id=#{id}
        """)
    Limits limits(long id);

    @Select("SELECT id FROM exam_type WHERE id=#{id} FOR UPDATE")
    Long lockType(long id);

    @Select("""
        SELECT id FROM exam_session WHERE country_id=#{b.countryId} AND type_id=#{b.typeId}
          AND level_id <=> #{e.levelId} AND city_id <=> #{e.cityId} AND center_id <=> #{e.centerId}
          AND exam_date_start=#{e.examDateStart} AND exam_date_end <=> #{e.examDateEnd} FOR UPDATE
        """)
    Long match(Batch b, Entry e);

    @Select("SELECT version FROM exam_session WHERE id=#{id} FOR UPDATE")
    Long lockSession(long id);

    @Select("""
        SELECT s.id,s.version,c.missing_count FROM exam_session_source c JOIN exam_session s ON s.id=c.session_id
        WHERE c.verification_id=#{verification} AND s.archive_at>#{now} AND s.published
          AND s.status IN ('SCHEDULED','RESCHEDULED') ORDER BY s.id FOR UPDATE
        """)
    List<Citation> tracked(long verification, Instant now);

    @Select("""
        SELECT COUNT(*) FROM exam_session_source WHERE session_id=#{session} AND verification_id=#{verification}
        """)
    int linked(long session, long verification);

    @Update("""
        UPDATE exam_session_source SET missing_count=#{count},last_verified_at=COALESCE(#{observed},last_verified_at)
        WHERE session_id=#{session} AND verification_id=#{verification}
        """)
    int mark(long session, long verification, int count, Instant observed);

    @Select("""
        SELECT s.id FROM exam_session s JOIN exam_session_source c ON c.session_id=s.id
        JOIN supported_scope a ON a.country_id=s.country_id AND a.type_id=s.type_id
        WHERE s.entry_type='MANUAL' AND s.archive_at>#{now}
          AND NOT EXISTS (SELECT 1 FROM review_task r WHERE r.kind='MANUAL_CHECK' AND r.session_id=s.id
              AND r.result='DEFER' AND r.business_version=s.version AND r.resolved_at>TIMESTAMPADD(DAY,
                -(SELECT CAST(setting_value AS SIGNED) FROM system_setting WHERE setting_key='review.manual_interval_days'),#{now}))
        GROUP BY s.id HAVING MAX(c.verification_id) IS NULL AND MIN(c.last_verified_at)<=TIMESTAMPADD(DAY,
             -(SELECT CAST(setting_value AS SIGNED) FROM system_setting WHERE setting_key='review.manual_interval_days'),#{now})
        """)
    List<Long> overdue(Instant now);

    @Update("""
        UPDATE review_task t JOIN exam_session s ON s.id=t.session_id
        SET t.status='CANCELLED',t.version=t.version+1,t.updated_at=#{now},t.resolved_at=#{now},t.result='SESSION_UPDATED'
        WHERE t.status='PENDING' AND t.kind='MANUAL_CHECK' AND (s.version<>t.business_version OR s.entry_type<>'MANUAL')
        """)
    void cancelEdited(Instant now);

    @Update("""
        UPDATE collection_task t JOIN collection_batch b ON b.task_id=t.id
        SET t.status='SUCCESS',t.phase='FINISHED',t.reason='VERIFIED_COMMIT',t.finished_at=#{now}
        WHERE t.status='INTERRUPTED' AND t.phase IN ('PUBLISHING','FINISHED') AND b.complete
          AND b.status='READY' AND b.handling='APPLIED' AND t.purpose='COLLECTION'
          AND t.plan_id=b.plan_id AND t.config_hash=b.parser_config_hash
        """)
    int verifyCommits(Instant now);

    @Update("UPDATE exam_session_source SET last_verified_at=#{now} WHERE session_id=#{id} AND verification_id IS NULL")
    int confirm(long id, Instant now);

    @Update("""
        UPDATE review_task t JOIN exam_session s ON s.id=t.session_id
        SET t.status='CANCELLED',t.version=t.version+1,t.updated_at=#{now},t.resolved_at=#{now},t.result='ARCHIVED'
        WHERE t.status='PENDING' AND t.kind IN ('MANUAL_CHECK','MISSING') AND s.archive_at<=#{now}
        """)
    void cancelArchived(Instant now);
}
