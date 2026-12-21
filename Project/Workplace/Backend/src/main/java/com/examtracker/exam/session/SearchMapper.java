package com.examtracker.exam.session;

import org.apache.ibatis.annotations.*;
import java.time.*;
import java.util.List;
import static com.examtracker.exam.session.SessionData.*;

@Mapper
interface SearchMapper {
    record Row(long id, long typeId, Long levelId, long countryId, Long cityId, Long centerId,
               String brand, String examName, String language, String level, String country, String city, String center,
               LocalDate examDateStart, LocalDate examDateEnd, String timezone, Status status,
               Instant archiveAt, Instant updatedAt, boolean published, long version,
               LocalDate originalStart, LocalDate originalEnd, LocalDate earliest) {}
    record Facet(String optionKey, long total) {}
    record Registration(long targetId, long sessionId, String slotKey, String label, Opening openingMode,
                        LocalDate startDate, LocalTime startTime, String timezone, Method method,
                        String address) {}
    record Citation(long sessionId, String url, Instant verifiedAt, Integer intervalDays, boolean pending) {}

    record Proof(long centerId, long sessionId) {}
    @SelectProvider(type = SearchSql.class, method = "centerEvidence")
    List<Proof> evidence(@Param("q") Search q, @Param("now") Instant now);

    record Site(long id, String name, long cityId, String officialUrl, String sourceUrl, Instant verifiedAt) {}
    @Select("""
        <script>
        SELECT e.id,e.center_name,e.city_id,e.official_url,a.source_url,a.verified_at
        FROM exam_center e JOIN city c ON c.id=e.city_id AND c.enabled
        JOIN country n ON n.id=c.country_id AND n.enabled
        JOIN supported_scope s ON s.country_id=n.id AND s.type_id=#{q.typeIds[0]}
        LEFT JOIN center_exam_association a ON a.center_id=e.id AND a.enabled AND a.type_id=s.type_id
          <choose><when test="q.levelIds != null">AND a.level_id=#{q.levelIds[0]}</when>
          <otherwise>AND a.level_id IS NULL</otherwise></choose>
        WHERE e.enabled AND n.id=#{q.countryIds[0]}
        <if test="q.cityIds != null">AND c.id=#{q.cityIds[0]}</if>
        <if test="q.centerIds != null">AND e.id=#{q.centerIds[0]}</if>
        ORDER BY c.name_en,e.center_name,e.id
        </script>
        """)
    List<Site> sites(@Param("q") Search q);

    @SelectProvider(type = SearchSql.class, method = "count")
    long count(@Param("q") Search q, @Param("now") Instant now, @Param("admin") boolean admin);

    @SelectProvider(type = SearchSql.class, method = "page")
    List<Row> page(@Param("q") Search q, @Param("now") Instant now,
                   @Param("admin") boolean admin, @Param("offset") long offset);

    @SelectProvider(type = SearchSql.class, method = "facet")
    List<Facet> facet(@Param("q") Search q, @Param("now") Instant now,
                      @Param("dimension") SearchSql.Dimension dimension);

    @Select("""
        <script>
        SELECT target_id,session_id,slot_key,label,opening_mode,start_date,start_time,timezone,method,address
        FROM effective_window WHERE target_id IN
        <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
        ORDER BY target_id, start_date IS NULL, start_date, slot_key
        </script>
        """)
    List<Registration> windows(@Param("ids") List<Long> ids);

    @Select("""
        <script>
        SELECT c.session_id, d.source_url, c.last_verified_at,
               IF(sc.verification_id IS NULL,NULL,scope.interval_days),
               (sc.missing_count>0 OR EXISTS (SELECT 1 FROM review_task rt WHERE rt.session_id=c.session_id
                  AND rt.status='PENDING' AND rt.kind IN ('CONFLICT','ANOMALY','MISSING')))
        FROM <choose><when test="admin">exam_session_source</when><otherwise>public_citation</otherwise></choose> c
        JOIN data_source d ON d.id=c.source_id
        JOIN exam_session_source sc ON sc.session_id=c.session_id AND sc.source_id=c.source_id
        JOIN exam_session sess ON sess.id=c.session_id
        LEFT JOIN collection_scope scope ON scope.country_id=sess.country_id AND scope.type_id=sess.type_id
        WHERE c.session_id IN
        <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
        ORDER BY c.session_id,c.source_id
        </script>
        """)
    List<Citation> citations(@Param("ids") List<Long> ids, @Param("admin") boolean admin);

    @Select("SELECT CAST(setting_value AS UNSIGNED) FROM system_setting WHERE setting_key='review.manual_interval_days'")
    long reviewDays();
}
