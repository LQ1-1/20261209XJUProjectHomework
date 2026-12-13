package com.examtracker.admin;

import com.baomidou.mybatisplus.annotation.TableName;
import com.examtracker.common.entity.VersionedEntity;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("admin_account")
public class AdminAccount extends VersionedEntity {
    public enum Role { SUPER_ADMIN, ADMIN }

    private String username;
    private String passwordHash;
    private Role role;
    private boolean enabled;
    private boolean mustChangePassword;
}
