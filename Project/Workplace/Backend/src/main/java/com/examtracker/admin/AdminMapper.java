package com.examtracker.admin;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.*;

@Mapper
public interface AdminMapper extends BaseMapper<AdminAccount> {
    @Select("SELECT * FROM admin_account WHERE username = #{username}")
    AdminAccount byUsername(String username);

    @Select("SELECT * FROM admin_account WHERE role = 'SUPER_ADMIN'")
    AdminAccount superAdmin();

    @Insert("INSERT INTO operation_log (actor_id, action, target_id) VALUES (#{actor}, #{action}, #{target})")
    void log(@Param("actor") Long actor, @Param("action") String action, @Param("target") Long target);
}
