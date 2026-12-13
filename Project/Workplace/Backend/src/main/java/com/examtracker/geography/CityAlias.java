package com.examtracker.geography;

import com.baomidou.mybatisplus.annotation.TableName;
import com.examtracker.common.entity.VersionedEntity;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("city_alias")
class CityAlias extends VersionedEntity {
    private Long cityId;
    private String aliasName;
}
