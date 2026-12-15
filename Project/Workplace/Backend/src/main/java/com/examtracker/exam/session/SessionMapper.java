package com.examtracker.exam.session;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.*;
import java.time.Instant;
import java.util.List;
import static com.examtracker.exam.session.SessionData.*;

@Mapper
interface SessionMapper extends BaseMapper<ExamSession> {
    // Serialize competing inserts even when location columns are NULL.
    @Select("SELECT id FROM exam_type WHERE id=#{typeId} FOR UPDATE")
    Long lockType(long typeId);

    @Select("""
        SELECT * FROM exam_session WHERE type_id=#{typeId} AND level_id <=> #{levelId}
          AND country_id=#{countryId} AND city_id <=> #{cityId} AND center_id <=> #{centerId}
          AND exam_date_start=#{examDateStart} AND exam_date_end <=> #{examDateEnd}
        FOR UPDATE
        """)
    ExamSession duplicate(ExamSession candidate);

    @Select("""
        SELECT COALESCE(e.timezone,c.timezone) FROM country n
        LEFT JOIN city c ON c.country_id=n.id AND c.id=#{cityId} AND c.enabled
        LEFT JOIN exam_center e ON e.city_id=c.id AND e.id=#{centerId} AND e.enabled
        WHERE n.id=#{countryId} AND n.enabled AND c.id IS NOT NULL
          AND (#{centerId} IS NULL OR e.id IS NOT NULL)
        """)
    String locationZone(Input data);

    @Select("SELECT COUNT(*) FROM country WHERE id=#{id} AND enabled")
    int activeCountry(long id);

    @Select("SELECT COUNT(*) FROM exam_session WHERE parent_session_id=#{id}")
    int children(long id);

    @Select("""
        SELECT slot_key,label,opening_mode,start_date,start_time,timezone,method,address,inheritable
        FROM registration_window WHERE session_id=#{id} AND NOT deleted ORDER BY slot_key
        """)
    List<Window> windows(long id);

    @Update("UPDATE registration_window SET deleted=1,version=version+1 WHERE session_id=#{id} AND slot_key=#{key} AND NOT deleted")
    void retire(long id, String key);

    @Insert("""
        INSERT INTO registration_window
        (session_id,slot_key,label,opening_mode,start_date,start_time,timezone,method,address,inheritable)
        VALUES (#{id},#{w.slotKey},#{w.label},#{w.openingMode},#{w.startDate},#{w.startTime},
                #{w.timezone},#{w.method},#{w.address},#{w.inheritable})
        """)
    void addWindow(long id, Window w);

    @Select("""
        SELECT d.source_url FROM exam_session_source s JOIN data_source d ON s.source_id=d.id
        WHERE s.session_id=#{id} ORDER BY d.id
        """)
    List<String> sources(long id);

    @Insert("INSERT INTO data_source (source_url) VALUES (#{url}) ON DUPLICATE KEY UPDATE id=id")
    void ensureSource(String url);

    @Delete("DELETE FROM exam_session_source WHERE session_id=#{id}")
    void clearSources(long id);

    @Insert("""
        INSERT INTO exam_session_source (session_id,source_id,last_verified_at)
        SELECT #{id},id,#{verified} FROM data_source WHERE url_hash=UNHEX(SHA2(#{url},256))
        ON DUPLICATE KEY UPDATE last_verified_at=#{verified}
        """)
    void cite(long id, String url, Instant verified);

    @Insert("""
        INSERT INTO exam_session_source(session_id,source_id,last_verified_at,verification_id)
        SELECT #{id},v.source_id,#{at},v.id FROM source_verification v
        JOIN exam_session s ON s.id=#{id} AND s.country_id=v.country_id
        WHERE v.id=#{verification} AND v.state='APPROVED'
        ON DUPLICATE KEY UPDATE last_verified_at=#{at},verification_id=#{verification},missing_count=0
        """)
    void citeVerified(long id, long verification, Instant at);

    @Insert("INSERT INTO exam_change_history(session_id,version,actor_id,snapshot) VALUES(#{id},#{version},#{actor},#{snapshot})")
    void record(long id, long version, Long actor, String snapshot);

    @Select("SELECT version,actor_id,created_at,snapshot FROM exam_change_history WHERE session_id=#{id} ORDER BY version DESC")
    List<Revision> history(long id);
}
