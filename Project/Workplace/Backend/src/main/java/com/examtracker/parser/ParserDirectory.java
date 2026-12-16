package com.examtracker.parser;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
interface ParserDirectory {
    record Target(String country, String examName, String brand) {}
    record Level(long id, String name, boolean enabled) {}

    @Select("""
        SELECT c.code, t.name, b.name AS brand FROM country c JOIN exam_type t ON t.id=#{type}
        JOIN exam_brand b ON b.id=t.brand_id JOIN exam_language l ON l.id=t.language_id
        WHERE c.id=#{country} AND c.enabled AND t.enabled AND b.enabled AND l.enabled
        """)
    Target target(long country, long type);

    @Select("""
        SELECT l.id,l.name,l.enabled FROM exam_type_level a JOIN exam_level l ON a.level_id=l.id
        WHERE a.type_id=#{type}
        """)
    List<Level> levels(long type);
}
