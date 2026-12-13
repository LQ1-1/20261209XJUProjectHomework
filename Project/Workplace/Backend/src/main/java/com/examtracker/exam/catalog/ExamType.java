package com.examtracker.exam.catalog;

import com.baomidou.mybatisplus.annotation.TableName;
import com.examtracker.common.entity.VersionedEntity;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("exam_type")
class ExamType extends VersionedEntity {
    private Long brandId;
    private Long languageId;
    private String name;
    private boolean enabled;
}
