package com.examtracker.common.directory;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.examtracker.admin.AdminMapper;
import com.examtracker.common.entity.VersionedEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.*;

@Component
@RequiredArgsConstructor
@Transactional
public class DirectoryWriter {
    private final AdminMapper audit;

    public static <T> T required(BaseMapper<T> mapper, long id) {
        var row = mapper.selectById(id);
        if (row == null) throw new ResponseStatusException(NOT_FOUND);
        return row;
    }

    public <T extends VersionedEntity> T save(BaseMapper<T> mapper, T row, Long version, Long actor, String kind) {
        boolean create = row.getId() == null;
        if (create != (version == null)) throw new ResponseStatusException(BAD_REQUEST);
        row.setUpdatedBy(actor);
        try {
            if (create) {
                row.setCreatedBy(actor);
                mapper.insert(row);
            } else {
                row.setVersion(version);
                if (mapper.updateById(row) != 1) throw new ResponseStatusException(CONFLICT);
            }
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(CONFLICT);
        }
        audit.log(actor, (create ? "CREATE_" : "UPDATE_") + kind, row.getId());
        return row;
    }

    public void logDelete(long actor, String kind, long id) {
        audit.log(actor, "DELETE_" + kind, id);
    }
}
