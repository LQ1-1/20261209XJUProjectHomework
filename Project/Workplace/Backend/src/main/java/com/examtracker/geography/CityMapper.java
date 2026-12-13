package com.examtracker.geography;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import java.util.List;

@Mapper
interface CityMapper extends BaseMapper<City> {
    @Select("""
        SELECT DISTINCT c.* FROM city c LEFT JOIN city_alias a ON a.city_id = c.id
        WHERE c.country_id = #{countryId}
          AND (#{name} IN (c.name_en, c.name_de, c.name_local, c.name_zh) OR a.alias_name = #{name})
        ORDER BY c.id
        """)
    List<City> match(long countryId, String name);
}
