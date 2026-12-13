package com.examtracker.common.directory;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.examtracker.common.entity.VersionedEntity;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public abstract class NamedEntry extends VersionedEntity {
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String nameZh;
    private String nameEn;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String nameDe;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String nameLocal;
    private boolean enabled;

    public Names names() {
        return new Names(nameZh, nameEn, nameDe, nameLocal);
    }

    public void rename(Names names) {
        nameZh = names.zh();
        nameEn = names.en();
        nameDe = names.de();
        nameLocal = names.local();
    }
}
