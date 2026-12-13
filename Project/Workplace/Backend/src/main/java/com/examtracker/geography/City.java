package com.examtracker.geography;

import com.baomidou.mybatisplus.annotation.TableName;
import com.examtracker.common.directory.NamedEntry;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("city")
class City extends NamedEntry {
    private Long countryId;
    private String timezone;
}
