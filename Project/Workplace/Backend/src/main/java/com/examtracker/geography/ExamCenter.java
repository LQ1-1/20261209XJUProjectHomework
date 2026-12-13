package com.examtracker.geography;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.examtracker.common.entity.VersionedEntity;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("exam_center")
class ExamCenter extends VersionedEntity {
    private Long cityId;
    private String centerName;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String officialUrl;
    private String timezone;
    private boolean enabled;
}
