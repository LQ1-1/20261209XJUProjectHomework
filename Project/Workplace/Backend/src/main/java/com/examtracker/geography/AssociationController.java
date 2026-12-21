package com.examtracker.geography;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.examtracker.common.directory.DirectoryWriter;
import com.examtracker.exam.catalog.CatalogService;
import com.examtracker.security.AdminPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.util.List;
import static org.springframework.http.HttpStatus.*;
import static com.examtracker.common.directory.DirectoryWriter.required;

@RestController
@RequestMapping("/api/v1/admin/geography/centers/{centerId}/exam-associations")
@RequiredArgsConstructor
@Transactional
class AssociationController {
    private final AssociationMapper links;
    private final ExamCenterMapper centers;
    private final CatalogService catalog;
    private final DirectoryWriter writer;

    record Input(@Positive long typeId, @Positive Long levelId, @NotBlank @Size(max=1024) String sourceUrl,
                 @NotNull @PastOrPresent Instant verifiedAt, @NotNull Boolean enabled, @PositiveOrZero Long version) {}
    record View(long id, long centerId, long typeId, Long levelId, String sourceUrl,
                Instant verifiedAt, boolean enabled, long version) {
        static View of(CenterAssociation row) {
            return new View(row.getId(), row.getCenterId(), row.getTypeId(), row.getLevelId(),
                    row.getSourceUrl(), row.getVerifiedAt(), row.isEnabled(), row.getVersion());
        }
    }

    @GetMapping
    public List<View> list(@PathVariable long centerId) {
        required(centers, centerId);
        return links.selectList(Wrappers.<CenterAssociation>lambdaQuery()
                .eq(CenterAssociation::getCenterId, centerId).orderByAsc(CenterAssociation::getId))
                .stream().map(View::of).toList();
    }

    @PostMapping
    @ResponseStatus(CREATED)
    public View create(@PathVariable long centerId, @Valid @RequestBody Input input,
                       @AuthenticationPrincipal AdminPrincipal actor) {
        return save(centerId, new CenterAssociation(), input, actor.id());
    }

    @PutMapping("/{id}")
    public View update(@PathVariable long centerId, @PathVariable long id, @Valid @RequestBody Input input,
                       @AuthenticationPrincipal AdminPrincipal actor) {
        var row = required(links, id);
        if (row.getCenterId() != centerId) throw new ResponseStatusException(NOT_FOUND);
        return save(centerId, row, input, actor.id());
    }

    private View save(long centerId, CenterAssociation row, Input input, long actor) {
        required(centers, centerId);
        var type = catalog.list(false).types().stream().filter(t -> t.id() == input.typeId())
                .findFirst().orElseThrow(() -> new ResponseStatusException(BAD_REQUEST));
        if (input.levelId() == null ? !type.levelIds().isEmpty() : !type.levelIds().contains(input.levelId()))
            throw new ResponseStatusException(BAD_REQUEST);
        GeographyService.validateWebsite(input.sourceUrl());
        if (input.sourceUrl().contains("#")) throw new ResponseStatusException(BAD_REQUEST);
        row.setCenterId(centerId);
        row.setTypeId(input.typeId());
        row.setLevelId(input.levelId());
        row.setSourceUrl(input.sourceUrl());
        row.setVerifiedAt(input.verifiedAt());
        row.setEnabled(input.enabled());
        return View.of(writer.save(links, row, input.version(), actor, "CENTER_EXAM_ASSOCIATION"));
    }
}
