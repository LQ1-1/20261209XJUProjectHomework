package com.examtracker.collector;

import com.examtracker.datasource.SourceData.Permit;
import com.examtracker.datasource.SourceData.Purpose;
import org.apache.ibatis.annotations.*;

import java.time.Instant;
import java.util.List;

@Mapper
interface DispatchMapper {
    record Task(long id, long planId, Purpose purpose, long planVersion, long scopeVersion, String hash,
                long permissionId, String urlHash, String host, int priority, Instant scheduledAt,
                String status, String phase, Long requestId, String reason, Instant finishedAt) {}
    record Schedule(Instant nextRunAt, int priority, Instant lastSuccessAt, int consecutiveFailures, String pausedReason) {}
    record Access(Instant lastAttemptAt, Instant lastSuccessAt, Instant nextAllowedAt, Integer lastHttpStatus) {}

    @Select("SELECT setting_value FROM system_setting WHERE setting_key=CONCAT('collection.',#{key})")
    int setting(String key);

    @Insert("""
        INSERT INTO collection_schedule(plan_id,next_run_at,priority) VALUES(#{id},#{now},2)
        ON DUPLICATE KEY UPDATE next_run_at=#{now},priority=2,paused_reason=NULL,consecutive_failures=0
        """)
    void start(long id, Instant now);

    @Update("""
        UPDATE collection_schedule SET next_run_at=NULL, paused_reason=#{reason} WHERE plan_id=#{id}
        """)
    void stop(long id, String reason);

    @Update("""
        UPDATE collection_schedule SET next_run_at=TIMESTAMPADD(DAY,#{days},last_success_at)
        WHERE plan_id=#{id} AND last_success_at IS NOT NULL AND next_run_at IS NOT NULL
          AND priority=3 AND consecutive_failures=0
        """)
    void changeInterval(long id, int days);

    @Select("""
        SELECT next_run_at,priority,last_success_at,consecutive_failures,paused_reason
        FROM collection_schedule WHERE plan_id=#{id}
        """)
    Schedule schedule(long id);

    @Select("""
        SELECT s.plan_id FROM collection_schedule s
        WHERE s.next_run_at<=#{now} AND NOT EXISTS (
          SELECT 1 FROM collection_task t WHERE t.plan_id=s.plan_id AND t.purpose='COLLECTION' AND t.active_slot=1)
        ORDER BY s.next_run_at,s.plan_id LIMIT 500
        """)
    List<Long> due(Instant now);

    @Update("""
        UPDATE collection_schedule SET next_run_at=#{next}, priority=3, consecutive_failures=#{failures},
          paused_reason=#{reason},last_success_at=COALESCE(#{success},last_success_at)
        WHERE plan_id=#{id}
        """)
    void advance(long id, Instant next, int failures, String reason, Instant success);

    @Insert("""
        INSERT INTO collection_task(plan_id,purpose,plan_version,scope_version,config_hash,permission_id,
          normalized_url_hash,host,priority,scheduled_at,actor_id)
        VALUES(#{p.planId},#{p.purpose},#{p.planVersion},#{p.scopeVersion},#{p.hash},#{p.permissionId},
          #{url.hash},#{url.host},#{priority},#{at},#{actor})
        ON DUPLICATE KEY UPDATE priority=LEAST(priority,#{priority}),actor_id=COALESCE(actor_id,#{actor})
        """)
    void enqueue(Permit p, RequestTarget url, int priority, Instant at, Long actor);

    String TASK = """
        SELECT t.id,t.plan_id,t.purpose,t.plan_version,t.scope_version,t.config_hash,t.permission_id,
               t.normalized_url_hash,t.host,t.priority,t.scheduled_at,t.status,t.phase,t.request_id,t.reason,t.finished_at
        FROM collection_task t
        """;

    @Select(TASK + " WHERE t.plan_id=#{id} AND t.purpose=#{purpose} AND t.active_slot=1 FOR UPDATE")
    Task current(long id, Purpose purpose);

    @Select("""
        <script>
        """ + TASK + """
        WHERE t.status='PENDING' AND t.priority=2 AND t.purpose='COLLECTION' AND t.plan_id IN
        <foreach collection="plans" item="id" open="(" separator="," close=")">#{id}</foreach>
        ORDER BY t.scheduled_at, t.id
        </script>
        """)
    List<Task> firstRuns(List<Long> plans);

    @Update("""
        UPDATE collection_task SET status='RUNNING',phase='PARSING',request_id=NULL
        WHERE id=#{id} AND status='PENDING' AND priority=2
        """)
    int claimCached(long id);

    @Select(TASK + " WHERE t.plan_id=#{id} AND NOT t.log_retired ORDER BY t.id DESC LIMIT 20")
    List<Task> recent(long id);

    @Select(TASK + """
        LEFT JOIN source_request_state r ON r.normalized_url_hash=t.normalized_url_hash
        LEFT JOIN collection_host h ON h.host=t.host
        WHERE t.status='PENDING' AND t.scheduled_at<=#{now}
          AND (r.next_allowed_at IS NULL OR (r.next_allowed_at<=#{now}
               AND NOT EXISTS (
                 SELECT 1 FROM collection_task other JOIN source_permission p ON p.id=other.permission_id
                 WHERE other.normalized_url_hash=t.normalized_url_hash AND other.status='PENDING'
                   AND TIMESTAMPADD(DAY,p.minimum_days,r.last_attempt_at)>#{now})))
          AND h.running_task_id IS NULL AND (h.next_allowed_at IS NULL OR h.next_allowed_at<=#{now})
        ORDER BY IF(t.scheduled_at<=TIMESTAMPADD(HOUR,-1,#{now}),1,t.priority),t.scheduled_at,t.id LIMIT 1
        """)
    Task candidate(Instant now);

    @Select(TASK + """
        WHERE t.normalized_url_hash=#{hash} AND t.status='PENDING' AND t.scheduled_at<=#{now}
        ORDER BY t.id
        """)
    List<Task> pending(String hash, Instant now);

    @Select(TASK + " WHERE t.request_id=#{request} AND t.status='RUNNING' ORDER BY t.id")
    List<Task> running(long request);

    @Select("SELECT COUNT(*) FROM collection_task WHERE request_id=#{request} AND status='RUNNING'")
    int remaining(long request);

    @Update("""
        UPDATE collection_task SET status='RUNNING',request_id=#{request},phase='FETCHING'
        WHERE id=#{id} AND status='PENDING'
        """)
    int claim(long id, long request);

    @Update("UPDATE collection_task SET phase=#{phase} WHERE id=#{id} AND status='RUNNING'")
    int phase(long id, String phase);

    @Update("""
        UPDATE collection_task SET status=#{status},reason=#{reason},finished_at=#{at},
          phase=IF(#{status}='SUCCESS','FINISHED',phase)
        WHERE id=#{id} AND active_slot=1
        """)
    int finish(long id, String status, String reason, Instant at);

    @Update("""
        UPDATE collection_task SET status='CANCELLED',reason=#{reason},finished_at=#{now}
        WHERE plan_id=#{plan} AND purpose=#{purpose} AND active_slot=1
        """)
    void cancel(long plan, Purpose purpose, String reason, Instant now);

    @Select("""
        SELECT last_attempt_at,last_success_at,next_allowed_at,last_http_status FROM source_request_state
        WHERE normalized_url_hash=#{hash}
        """)
    Access access(String hash);

    @Insert("""
        INSERT INTO collection_host(host,next_allowed_at) VALUES(#{host},#{now})
        ON DUPLICATE KEY UPDATE host=host
        """)
    void ensureHost(String host, Instant now);

    @Update("""
        UPDATE collection_host SET running_task_id=#{request},next_allowed_at=#{next}
        WHERE host=#{host} AND running_task_id IS NULL AND next_allowed_at<=#{now}
        """)
    int acquireHost(String host, long request, Instant now, Instant next);

    @Select("SELECT next_allowed_at FROM collection_host WHERE host=#{host} AND running_task_id=#{request}")
    Instant nextPageAt(String host, long request);

    @Update("""
        UPDATE collection_host SET next_allowed_at=#{next}
        WHERE host=#{host} AND running_task_id=#{request} AND next_allowed_at<=#{now}
        """)
    int advanceHost(String host, long request, Instant now, Instant next);

    @Update("UPDATE collection_host SET running_task_id=NULL WHERE running_task_id=#{request}")
    void releaseHost(long request);

    @Insert("""
        INSERT INTO source_request_state(normalized_url_hash,last_attempt_at,next_allowed_at,last_task_id)
        VALUES(#{hash},#{now},#{next},#{request})
        ON DUPLICATE KEY UPDATE normalized_url_hash=normalized_url_hash
        """)
    void ensureUrl(String hash, Instant now, Instant next, long request);

    @Update("""
        UPDATE source_request_state SET last_attempt_at=#{now},next_allowed_at=#{next},last_http_status=NULL,
          last_task_id=#{request},accepting=TRUE,version=version+1
        WHERE normalized_url_hash=#{hash} AND ((last_task_id=#{request} AND version=0)
          OR (next_allowed_at<=#{now} AND TIMESTAMPADD(DAY,#{days},last_attempt_at)<=#{now}))
        """)
    int reserve(String hash, Instant now, Instant next, long request, int days);

    // Lock the admission window until the new task has joined or the transaction rolls back.
    @Select("""
        SELECT last_task_id FROM source_request_state WHERE normalized_url_hash=#{hash} AND accepting
          AND TIMESTAMPADD(DAY,#{days},last_attempt_at)<=next_allowed_at FOR UPDATE
        """)
    Long inFlight(String hash, int days);

    @Update("""
        UPDATE source_request_state SET accepting=FALSE, next_allowed_at=GREATEST(next_allowed_at,#{retry}),
          last_http_status=#{code},version=version+1 WHERE normalized_url_hash=#{hash} AND last_task_id=#{request}
        """)
    void seal(String hash, long request, Integer code, Instant retry);

    @Update("UPDATE collection_task SET http_status=#{code} WHERE request_id=#{request} AND status='RUNNING'")
    void recordHttp(long request, int code);

    @Update("UPDATE source_request_state SET accepting=FALSE WHERE accepting")
    void closeAdmissions();

    @Update("""
        UPDATE source_request_state SET accepting=FALSE,last_http_status=#{code},last_success_at=COALESCE(#{success},last_success_at),
          next_allowed_at=GREATEST(next_allowed_at,#{retry}),version=version+1
        WHERE normalized_url_hash=#{hash} AND last_task_id=#{request}
        """)
    void response(String hash, long request, Integer code, Instant success, Instant retry);

    @Update("""
        UPDATE collection_schedule c JOIN source_plan p ON p.id=c.plan_id JOIN collection_scope s ON s.id=p.scope_id
        SET c.next_run_at=TIMESTAMPADD(DAY,
          (TIMESTAMPDIFF(DAY,c.next_run_at,#{now}) DIV s.interval_days + 1)*s.interval_days,c.next_run_at),
          c.priority=3 WHERE c.next_run_at<=#{now}
        """)
    void skipCycles(Instant now);

    @Update("""
        UPDATE collection_task SET status=IF(status='PENDING','SKIPPED','INTERRUPTED'),
          reason=CASE WHEN phase='STAGING' THEN 'CHECK_BATCH'
                      WHEN phase='VALIDATING' THEN 'CHECK_LOCAL_RESUME'
                      WHEN phase IN ('PUBLISHING','FINISHED') THEN 'VERIFY_COMMIT'
                      ELSE 'RESTART' END, finished_at=#{now}
        WHERE status='RUNNING' OR (status='PENDING' AND scheduled_at<=#{now})
        """)
    void interrupt(Instant now);

    @Update("UPDATE collection_host SET running_task_id=NULL WHERE running_task_id IS NOT NULL")
    void resetHosts();
}
