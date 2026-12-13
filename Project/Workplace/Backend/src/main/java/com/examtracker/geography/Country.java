package com.examtracker.geography;

import com.baomidou.mybatisplus.annotation.TableName;
import com.examtracker.common.directory.NamedEntry;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("country")
class Country extends NamedEntry {
    private String code;
}
