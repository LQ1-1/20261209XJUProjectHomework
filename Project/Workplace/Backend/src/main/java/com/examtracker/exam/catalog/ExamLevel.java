package com.examtracker.exam.catalog;

import com.baomidou.mybatisplus.annotation.TableName;
import com.examtracker.common.entity.VersionedEntity;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("exam_level")
class ExamLevel extends VersionedEntity {
    private String name;
    private boolean enabled;
}
