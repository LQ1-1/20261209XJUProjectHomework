package com.examtracker.admin.dashboard;

import org.apache.ibatis.annotations.*;

import java.time.Instant;
import java.util.List;

import static com.examtracker.admin.dashboard.DashboardService.*;

@Mapper
interface DashboardMapper {
    @Select("SELECT setting_value FROM system_setting WHERE setting_key='admin.display_timezone'")
    String displayZone();

    @SelectProvider(type=DashboardSql.class,method="count")
    long count(Metric metric, PlanState state, Instant now);

    @SelectProvider(type=DashboardSql.class,method="page")
    List<Item> page(Metric metric, PlanState state, Instant now, int size, long offset);

    @Select("SELECT state,COUNT(*) FROM (" + DashboardSql.PLANS + ") plans GROUP BY state ORDER BY state")
    List<Group> plans(Instant now);

    @Select("SELECT kind,COUNT(*) FROM supported_review WHERE status='PENDING' GROUP BY kind ORDER BY kind")
    List<Group> pending();

    @Select("""
        SELECT id,plan_id,status,reason,http_status,created_at FROM collection_log
        WHERE purpose='COLLECTION' AND (NOT #{abnormal} OR status IN ('FAILED','INTERRUPTED','CANCELLED'))
        ORDER BY created_at DESC,id DESC LIMIT 10
        """)
    List<Run> recent(boolean abnormal);
}
