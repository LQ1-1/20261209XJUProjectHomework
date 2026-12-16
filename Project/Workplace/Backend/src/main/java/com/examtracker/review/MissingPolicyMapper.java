package com.examtracker.review;

import org.apache.ibatis.annotations.*;
import java.time.Instant;

@Mapper
interface MissingPolicyMapper {
    record Row(Integer percent, Integer minimum, Integer absolute, long version) {
        MissingPolicy.Values values() { return new MissingPolicy.Values(percent,minimum,absolute); }
    }

    @Select("""
        SELECT p.setting_value AS pct,m.setting_value AS minimum,a.setting_value AS absolute_limit,p.version
        FROM system_setting p JOIN system_setting m ON m.setting_key='review.missing_minimum'
        JOIN system_setting a ON a.setting_key='review.missing_absolute'
        WHERE p.setting_key='review.missing_percent'
        """)
    Row defaults();

    @Select("SELECT missing_percent,missing_minimum,missing_absolute,version FROM source_plan WHERE id=#{id}")
    Row source(long id);

    @Update("""
        UPDATE system_setting SET setting_value=#{value},version=version+1,updated_at=#{now}
        WHERE setting_key='review.missing_percent' AND version=#{version}
        """)
    int percent(int value, long version, Instant now);

    @Update("""
        UPDATE system_setting SET setting_value=#{value},version=version+1,updated_at=#{now}
        WHERE setting_key=#{key}
        """)
    int setting(String key, int value, Instant now);

    @Update("""
        UPDATE source_plan SET missing_percent=#{v.percent},missing_minimum=#{v.minimum},missing_absolute=#{v.absolute},
          updated_by=#{actor},updated_at=#{now},version=version+1 WHERE id=#{id} AND version=#{version}
        """)
    int override(long id, long version, MissingPolicy.Values v, long actor, Instant now);
}
