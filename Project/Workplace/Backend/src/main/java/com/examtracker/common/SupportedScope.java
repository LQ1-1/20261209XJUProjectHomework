package com.examtracker.common;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import java.util.Set;

@Mapper
public interface SupportedScope {
    @Select("SELECT type_id FROM supported_exam_type")
    Set<Long> types();

    @Select("SELECT EXISTS(SELECT 1 FROM supported_scope WHERE country_id=#{country} AND type_id=#{type})")
    boolean includes(long country, long type);

    @Select("""
        SELECT EXISTS(SELECT 1 FROM exam_session s JOIN supported_scope a
          ON a.type_id=s.type_id AND a.country_id=s.country_id WHERE s.id=#{id})
        """)
    boolean includesSession(long id);
}
