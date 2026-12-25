package com.examtracker.datasource;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.examtracker.exam.session.SearchSql;
import org.apache.ibatis.annotations.*;
import java.time.Instant;
import java.util.List;
import static com.examtracker.datasource.SourceData.*;

@Mapper
interface SourceMapper extends BaseMapper<SourcePlan> {
    record Pair(long countryId, long typeId, String country) {}

    @Select("""
        SELECT c.id, a.type_id, c.name_en FROM supported_scope a
        JOIN country c ON c.id=a.country_id JOIN exam_type t ON t.id=a.type_id
        JOIN exam_language l ON l.id=t.language_id JOIN exam_brand b ON b.id=t.brand_id
        WHERE c.code=#{code} AND c.enabled AND t.enabled AND l.enabled AND b.enabled
        """)
    List<Pair> candidates(String code);

    @Select("""
        SELECT EXISTS(SELECT 1 FROM source_submission WHERE source_id=#{id})
            OR EXISTS(SELECT 1 FROM source_plan p JOIN collection_scope c ON c.id=p.scope_id
                      JOIN supported_scope a ON a.type_id=c.type_id AND a.country_id=c.country_id
                      WHERE p.source_id=#{id})
        """)
    boolean known(long id);

    @Select("SELECT EXISTS(SELECT 1 FROM source_plan WHERE source_id=#{id})")
    boolean hasPlan(long id);

    @Select("SELECT EXISTS(SELECT 1 FROM visible_exam WHERE country_id=#{country} AND type_id=#{type})")
    boolean hasPublicDates(long country, long type);

    @Insert("INSERT INTO source_submission(source_id,submitted_by) VALUES(#{source},#{actor})")
    void submit(long source, long actor);

    @Select("""
        SELECT d.id,d.source_url,COALESCE(p.config_snapshot->>'$.input.name',p.draft_config->>'$.input.name'),
               p.id AS plan_id,CASE WHEN p.id IS NULL THEN 'WAITING'
                         WHEN p.config_snapshot IS NULL AND p.draft_config IS NULL THEN 'WAITING'
                         WHEN p.config_snapshot IS NULL THEN 'DRAFT'
                         WHEN p.enabled AND c.enabled THEN 'ACTIVE' ELSE 'PAUSED' END,
               COALESCE(p.updated_at,q.submitted_at) AS changed
        FROM data_source d LEFT JOIN source_submission q ON q.source_id=d.id
        LEFT JOIN (source_plan p JOIN collection_scope c ON c.id=p.scope_id
                   JOIN supported_scope a ON a.type_id=c.type_id AND a.country_id=c.country_id)
               ON p.source_id=d.id
        WHERE p.id IS NOT NULL OR q.source_id IS NOT NULL
        ORDER BY changed DESC,d.id DESC,p.id
        """)
    List<SourceIntake.Item> links();

    record Directory(String country, String examType, String brand, boolean active) {}

    @Select("""
        SELECT c.code,t.name,b.name AS brand,(c.enabled AND t.enabled AND b.enabled AND l.enabled)
        FROM country c JOIN exam_type t ON t.id=#{type}
        JOIN exam_brand b ON b.id=t.brand_id JOIN exam_language l ON l.id=t.language_id
        WHERE c.id=#{country}
        """)
    Directory directory(long country, long type);

    @Select("""
        SELECT id,request_id,http_status,permission_id,finished_at FROM collection_task
        WHERE id=#{task} AND plan_id=#{plan} AND config_hash=#{hash} AND purpose='ONLINE_TEST'
          AND status='SUCCESS' AND request_id IS NOT NULL AND http_status=200 AND NOT log_retired
        """)
    AccessRecord access(long plan, String hash, long task);

    // A task can outlive its staging data. Keep the decision visible without reconstructing expired counts.
    @Select("""
        SELECT t.id,t.batch_id,t.status,t.result,t.resolved_at,t.resolved_by,b.valid_count,b.issue_count
        FROM source_verification v JOIN review_task t ON t.verification_id=v.id AND t.kind='FIRST_BATCH'
        LEFT JOIN collection_batch b ON b.id=t.batch_id
        WHERE v.source_id=#{source} AND v.country_id=#{country} AND v.parser_config_hash=#{hash}
        ORDER BY t.id DESC LIMIT 1
        """)
    FirstReview firstReview(long source, long country, String hash);

    @Select("SELECT s.id,s.exam_date_start,COUNT(*) OVER()" + SearchSql.ACTIVE_EXAMS + """
         AND s.country_id=#{country} AND s.type_id=#{type}
         AND EXISTS (
           SELECT 1 FROM public_citation c JOIN exam_session_source x
             ON x.session_id=c.session_id AND x.source_id=c.source_id
           JOIN source_verification v ON v.id=x.verification_id
           WHERE c.session_id=s.id AND c.source_id=#{source} AND v.parser_config_hash=#{hash})
         ORDER BY s.exam_date_start,s.id LIMIT 5
        """)
    List<PublicExample> examples(long source, long country, long type, String hash, Instant now);

    @Select("SELECT setting_value FROM system_setting WHERE setting_key='collection.default_interval_days'")
    int defaultDays();

    String SCOPES = "SELECT id,country_id,type_id,interval_days,enabled,recheck_after,version FROM collection_scope";
    @Select(SCOPES + " WHERE (country_id,type_id) IN (SELECT country_id,type_id FROM supported_scope) ORDER BY id")
    List<Scope> scopes();

    @Select(SCOPES + " WHERE id=#{id}")
    Scope scope(long id);

    @Select(SCOPES + " WHERE id=#{id} FOR UPDATE")
    Scope lockScope(long id);

    @Select(SCOPES + " WHERE country_id=#{country} AND type_id=#{type}")
    Scope byPair(long country, long type);

    @Insert("""
        INSERT INTO collection_scope(country_id,type_id,interval_days,enabled,created_at,updated_at,created_by,updated_by)
        VALUES(#{in.countryId},#{in.typeId},#{days},#{in.enabled},#{now},#{now},#{actor},#{actor})
        """)
    void createScope(ScopeInput in, int days, Instant now, long actor);

    @Update("""
        UPDATE collection_scope SET interval_days=#{days},
          recheck_after=IF(NOT enabled AND #{in.enabled},#{now},recheck_after),
          enabled=#{in.enabled},updated_by=#{actor},updated_at=#{now},version=version+1
        WHERE id=#{id} AND version=#{in.version}
        """)
    int updateScope(long id, ScopeInput in, int days, Instant now, long actor);

    @Select("""
        SELECT COALESCE(MAX(r.minimum_days),1) FROM source_plan p
        JOIN source_permission r ON r.id=p.live_permission_id
        WHERE p.scope_id=#{id} AND p.enabled AND r.revoked_at IS NULL
          AND (r.expires_at IS NULL OR r.expires_at>#{now})
        """)
    int minimumDays(long id, Instant now);

    @Insert("INSERT INTO data_source(source_url) VALUES(#{url}) ON DUPLICATE KEY UPDATE id=id")
    void ensureCitation(String url);

    @Select("SELECT id FROM data_source WHERE url_hash=UNHEX(SHA2(#{url},256))")
    long citationId(String url);

    @Select("SELECT source_url FROM data_source WHERE id=#{id}")
    String citation(long id);

    record TemplateRef(long id, String templateId, int templateVersion, Integer ignoredVersion) {}

    @Select("""
        SELECT id,config_snapshot->>'$.input.templateId',
               CAST(config_snapshot->>'$.input.templateVersion' AS UNSIGNED),ignored_version
        FROM source_plan WHERE scope_id IN (SELECT id FROM collection_scope JOIN supported_scope USING(country_id,type_id))
          AND JSON_TYPE(config_snapshot->'$.input.templateId')='STRING' ORDER BY id
        """)
    List<TemplateRef> templateRefs();

    @Select("SELECT version FROM source_plan WHERE id=#{id} FOR UPDATE")
    long lockVersion(long id);

    @Select("SELECT * FROM source_plan WHERE scope_id=#{scopeId} ORDER BY id")
    List<SourcePlan> plans(long scopeId);

    @Insert("""
        INSERT INTO source_permission(plan_id,target_hash,allow_access,allow_extract,allow_storage,allow_display,
          evidence,restrictions,minimum_days,expires_at,reviewed_by,reviewed_at)
        VALUES(#{id},#{target},#{r.access},#{r.extract},#{r.storage},#{r.display},
          #{r.evidence},#{r.restrictions},#{r.minimumDays},#{r.expiresAt},#{actor},#{now})
        """)
    void recordPermission(long id, String target, Review r, long actor, Instant now);

    @Select("SELECT LAST_INSERT_ID()")
    long lastId();

    @Select("""
        SELECT id,plan_id,target_hash,allow_access,allow_extract,allow_storage,allow_display,
               evidence,restrictions,minimum_days,expires_at,reviewed_by,reviewed_at,revoked_at
        FROM source_permission WHERE id=#{id} AND plan_id=#{plan}
        """)
    Permission permission(long plan, long id);

    @Update("UPDATE source_permission SET revoked_at=#{now} WHERE id=#{id} AND revoked_at IS NULL")
    void revokePermission(long id, Instant now);

    @Update("UPDATE source_permission SET revoked_at=#{now} WHERE plan_id=#{id} AND revoked_at IS NULL")
    void revoke(long id, Instant now);

    @Insert("""
        INSERT INTO source_verification(source_id,country_id,parser_config_hash,state,created_at)
        VALUES(#{source},#{country},#{hash},#{state},#{now})
        ON DUPLICATE KEY UPDATE version=version+IF(state='PENDING_FIRST_RECORD' AND #{state}='PENDING_REVIEW',1,0),
          state=IF(state='PENDING_FIRST_RECORD' AND #{state}='PENDING_REVIEW','PENDING_REVIEW',state)
        """)
    void verifyScope(long source, long country, String hash, Verification state, Instant now);

    @Select("""
        SELECT state FROM source_verification
        WHERE source_id=#{source} AND country_id=#{country} AND parser_config_hash=#{hash}
        """)
    Verification verification(long source, long country, String hash);
}
