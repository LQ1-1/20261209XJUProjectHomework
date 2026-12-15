package com.examtracker.admin.dashboard;

import com.examtracker.exam.session.SearchSql;

import java.util.Map;

import static com.examtracker.admin.dashboard.DashboardService.*;

public final class DashboardSql {
    private DashboardSql() {}

    private static final String SOURCES = """
        FROM source_plan p JOIN active_scope a ON a.id=p.scope_id WHERE p.enabled
        """;
    static final String PLANS = """
        SELECT p.id,p.config_snapshot->>'$.input.name' AS label,
            CASE
              WHEN g.id IS NULL OR g.revoked_at IS NOT NULL OR g.expires_at<=#{now}
                OR NOT (g.allow_access AND g.allow_extract AND g.allow_storage AND g.allow_display)
                OR c.interval_days<g.minimum_days THEN 'UNAUTHORIZED'
              WHEN t.status IS NOT NULL THEN t.status
              WHEN r.paused_reason IS NOT NULL OR r.next_run_at IS NULL THEN 'PAUSED'
              WHEN r.consecutive_failures>0 THEN 'RETRYING'
              ELSE 'READY' END AS state,
            r.next_run_at
        FROM source_plan p JOIN active_scope a ON a.id=p.scope_id JOIN collection_scope c ON c.id=a.id
        LEFT JOIN source_permission g ON g.id=p.live_permission_id AND g.plan_id=p.id
        LEFT JOIN collection_schedule r ON r.plan_id=p.id
        LEFT JOIN collection_task t ON t.plan_id=p.id AND t.purpose='COLLECTION' AND t.active_slot=1
        WHERE p.enabled
        """;

    private static String items(Map<String,Object> args) {
        return switch ((Metric)args.get("metric")) {
            case COUNTRIES -> """
                SELECT DISTINCT n.id,COALESCE(n.name_zh,n.name_en) AS label,NULL AS state,NULL AS next_run_at
                FROM active_scope a JOIN country n ON n.id=a.country_id
                """;
            case BRANDS -> """
                SELECT DISTINCT b.id,b.name AS label,NULL AS state,NULL AS next_run_at
                FROM active_scope a JOIN exam_brand b ON b.id=a.brand_id
                """;
            case SOURCES -> """
                SELECT p.source_id AS id,MIN(p.config_snapshot->>'$.input.name') AS label,
                       NULL AS state,NULL AS next_run_at
                """ + SOURCES + " GROUP BY p.source_id";
            case EXAMS -> """
                SELECT s.id,CONCAT_WS(' ',s.exam_name,s.country_code,s.exam_date_start) AS label,
                       s.status AS state,NULL AS next_run_at
                """ + SearchSql.ACTIVE_EXAMS;
            case PLANS -> "SELECT * FROM (" + PLANS + ") plans"
                    + (args.get("state")==null ? "" : " WHERE state=#{state}");
        };
    }

    public static String count(Map<String,Object> args) {
        return "SELECT COUNT(*) FROM (" + items(args) + ") matches";
    }

    public static String page(Map<String,Object> args) {
        return items(args) + " ORDER BY id LIMIT #{size} OFFSET #{offset}";
    }
}
