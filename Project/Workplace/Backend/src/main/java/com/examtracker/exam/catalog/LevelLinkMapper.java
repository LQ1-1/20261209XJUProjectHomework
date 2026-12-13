package com.examtracker.exam.catalog;

import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
interface LevelLinkMapper {
    record Link(long typeId, long levelId) {}

    @Select("SELECT type_id, level_id FROM exam_type_level ORDER BY type_id, level_id")
    List<Link> list();

    @Insert("INSERT INTO exam_type_level (type_id, level_id) VALUES (#{typeId}, #{levelId})")
    void add(long typeId, long levelId);

    @Delete("DELETE FROM exam_type_level WHERE type_id = #{typeId} AND level_id = #{levelId}")
    void remove(long typeId, long levelId);

    @Select("SELECT level_id FROM exam_type_level WHERE type_id = #{typeId} ORDER BY level_id")
    List<Long> byType(long typeId);
}
