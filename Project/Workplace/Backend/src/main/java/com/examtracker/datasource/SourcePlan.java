package com.examtracker.datasource;

import com.baomidou.mybatisplus.annotation.*;
import com.examtracker.common.entity.VersionedEntity;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;

@Getter
@Setter
@TableName("source_plan")
class SourcePlan extends VersionedEntity {
    private Long scopeId;
    private Long sourceId;
    private boolean enabled;
    private String configSnapshot;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String draftConfig;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long draftBy;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Instant draftAt;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer ignoredVersion;
    private Long livePermissionId;
    private String liveHash;
}
