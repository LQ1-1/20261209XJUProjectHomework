package com.examtracker.audit;

import org.apache.ibatis.annotations.*;

import java.time.Instant;
import java.util.List;

import static com.examtracker.audit.AuditService.*;

@Mapper
interface AuditMapper {
    @Insert("""
        INSERT INTO operation_log(category,action,status,actor_id,created_at)
        VALUES('LOGIN',#{action},#{status},#{actor},#{at})
        """)
    void authentication(String action, String status, Long actor, Instant at);

    @Insert("""
        INSERT INTO scheduled_task_log(action,status,actor_id,affected,details,created_at)
        VALUES(#{name},#{status},#{actor},#{count},#{details},#{at})
        """)
    void job(String name, String status, Long actor, long count, String details, Instant at);

    String FILTER = """
        FROM audit_event
        WHERE (#{q.category} IS NULL OR category=#{q.category})
          AND (#{q.action} IS NULL OR action=#{q.action})
          AND (#{q.status} IS NULL OR status=#{q.status})
          AND (#{q.actorId} IS NULL OR actor_id=#{q.actorId})
          AND (#{q.targetId} IS NULL OR target_id=#{q.targetId})
          AND (#{q.from} IS NULL OR created_at>=#{q.from})
          AND (#{q.until} IS NULL OR created_at<#{q.until})
        """;

    @Select("SELECT COUNT(*) " + FILTER)
    long count(@Param("q") Query q);

    @Select("""
        SELECT id,category,action,status,actor_id,target_id,request_id,http_status,phase,reason,affected,details,created_at
        """ + FILTER + " ORDER BY created_at DESC,category,id DESC LIMIT #{q.size} OFFSET #{offset}")
    List<Event> events(@Param("q") Query q, @Param("offset") long offset);
}
