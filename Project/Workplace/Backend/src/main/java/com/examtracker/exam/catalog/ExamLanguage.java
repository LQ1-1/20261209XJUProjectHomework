package com.examtracker.exam.catalog;

import com.baomidou.mybatisplus.annotation.TableName;
import com.examtracker.common.directory.NamedEntry;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("exam_language")
class ExamLanguage extends NamedEntry {
    private String code;
}
