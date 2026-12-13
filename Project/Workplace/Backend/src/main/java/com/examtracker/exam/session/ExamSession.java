package com.examtracker.exam.session;

import com.baomidou.mybatisplus.annotation.*;
import com.examtracker.common.entity.VersionedEntity;
import lombok.Getter;
import lombok.Setter;
import java.time.*;
import static com.examtracker.exam.session.SessionData.*;

@Getter
@Setter
@TableName("exam_session")
class ExamSession extends VersionedEntity {
    private Long typeId;
    private Long levelId;
    private Long countryId;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long cityId;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long centerId;
    private Long parentSessionId;
    private LocalDate examDateStart;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDate examDateEnd;
    private String timezone;
    private Instant archiveAt;
    private Status status;
    private boolean published;
    private String entryType;
}
