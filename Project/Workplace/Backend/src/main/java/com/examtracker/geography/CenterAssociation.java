package com.examtracker.geography;

import com.baomidou.mybatisplus.annotation.*;
import com.examtracker.common.entity.VersionedEntity;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;

@Getter
@Setter
@TableName("center_exam_association")
class CenterAssociation extends VersionedEntity {
    private Long centerId;
    private Long typeId;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long levelId;
    private String sourceUrl;
    private Instant verifiedAt;
    private boolean enabled;
}
