package com.examtracker.common.entity;

import com.baomidou.mybatisplus.annotation.Version;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public abstract class VersionedEntity extends AuditableEntity {
    @Version
    private Long version = 0L;
}
