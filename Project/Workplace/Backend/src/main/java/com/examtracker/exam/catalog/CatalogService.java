package com.examtracker.exam.catalog;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.examtracker.common.directory.DirectoryWriter;
import com.examtracker.common.directory.Names;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static com.examtracker.common.directory.DirectoryWriter.required;
import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CatalogService {
    private final ExamBrandMapper brands;
    private final ExamLanguageMapper languages;
    private final ExamTypeMapper types;
    private final ExamLevelMapper levels;
    private final LevelLinkMapper links;
    private final DirectoryWriter writer;

    public record LanguageInput(@Valid @NotNull Names names, @NotNull Boolean enabled, @NotNull Long version) {}
    public record LabelInput(@NotBlank @Size(max = 128) String name, @NotNull Boolean enabled, Long version) {}
    public record TypeInput(@Positive long brandId, @Positive long languageId,
                            @NotBlank @Size(max = 200) String name,
                            @NotNull Set<@NotNull @Positive Long> levelIds,
                            @NotNull Boolean enabled, Long version) {}

    public record Label(long id, String name, boolean enabled, long version) {}
    public record Language(long id, String code, Names names, boolean enabled, long version) {}
    public record Type(long id, long brandId, long languageId, String name,
                       List<Long> levelIds, boolean enabled, long version) {}
    public record Catalog(List<Language> languages, List<Label> brands, List<Type> types, List<Label> levels) {}

    private final com.examtracker.common.SupportedScope supported;

    public Catalog active() {
        var all = list(true);
        var ids = supported.types();
        var types = all.types().stream().filter(t -> ids.contains(t.id())).toList();
        return new Catalog(
                all.languages().stream().filter(l -> types.stream().anyMatch(t -> t.languageId() == l.id())).toList(),
                all.brands().stream().filter(b -> types.stream().anyMatch(t -> t.brandId() == b.id())).toList(),
                types, all.levels().stream().filter(l -> types.stream().anyMatch(t -> t.levelIds().contains(l.id()))).toList());
    }

    public Catalog list(boolean activeOnly) {
        var languageList = languages.selectList(Wrappers.<ExamLanguage>lambdaQuery()
                .eq(activeOnly, ExamLanguage::isEnabled, true).orderByAsc(ExamLanguage::getCode))
                .stream().map(this::language).toList();
        var brandList = brands.selectList(Wrappers.<ExamBrand>lambdaQuery()
                .eq(activeOnly, ExamBrand::isEnabled, true).orderByAsc(ExamBrand::getName))
                .stream().map(this::brand).toList();
        var levelList = levels.selectList(Wrappers.<ExamLevel>lambdaQuery()
                .eq(activeOnly, ExamLevel::isEnabled, true).orderByAsc(ExamLevel::getName))
                .stream().map(this::level).toList();

        var brandIds = brandList.stream().map(Label::id).collect(Collectors.toSet());
        var languageIds = languageList.stream().map(Language::id).collect(Collectors.toSet());
        var levelIds = levelList.stream().map(Label::id).collect(Collectors.toSet());
        var byType = links.list().stream().collect(Collectors.groupingBy(LevelLinkMapper.Link::typeId,
                Collectors.mapping(LevelLinkMapper.Link::levelId, Collectors.toList())));
        var typeList = types.selectList(Wrappers.<ExamType>lambdaQuery()
                .eq(activeOnly, ExamType::isEnabled, true).orderByAsc(ExamType::getName))
                .stream().filter(t -> brandIds.contains(t.getBrandId()) && languageIds.contains(t.getLanguageId()))
                // A type with only disabled levels must not turn into an ungraded test.
                .filter(t -> !byType.containsKey(t.getId()) || byType.get(t.getId()).stream().anyMatch(levelIds::contains))
                .map(t -> type(t, byType.getOrDefault(t.getId(), List.of()).stream()
                        .filter(levelIds::contains).toList())).toList();
        return new Catalog(languageList, brandList, typeList, levelList);
    }

    @Transactional
    public Language updateLanguage(long id, LanguageInput input, long actor) {
        var row = required(languages, id);
        row.rename(input.names());
        row.setEnabled(input.enabled());
        return language(writer.save(languages, row, input.version(), actor, "EXAM_LANGUAGE"));
    }

    @Transactional
    public Label saveBrand(Long id, LabelInput input, long actor) {
        var row = id == null ? new ExamBrand() : required(brands, id);
        row.setName(Names.clean(input.name()));
        row.setEnabled(input.enabled());
        return brand(writer.save(brands, row, input.version(), actor, "EXAM_BRAND"));
    }

    @Transactional
    public Label saveLevel(Long id, LabelInput input, long actor) {
        if (input.name().length() > 64) throw new ResponseStatusException(BAD_REQUEST);
        var row = id == null ? new ExamLevel() : required(levels, id);
        row.setName(Names.clean(input.name()));
        row.setEnabled(input.enabled());
        return level(writer.save(levels, row, input.version(), actor, "EXAM_LEVEL"));
    }

    @Transactional
    public Type saveType(Long id, TypeInput input, long actor) {
        var row = id == null ? new ExamType() : required(types, id);
        required(brands, input.brandId());
        required(languages, input.languageId());
        if (!input.levelIds().isEmpty() && levels.selectByIds(input.levelIds()).size() != input.levelIds().size())
            throw new ResponseStatusException(BAD_REQUEST, "Unknown level");
        row.setName(Names.clean(input.name()));
        row.setBrandId(input.brandId());
        row.setLanguageId(input.languageId());
        row.setEnabled(input.enabled());
        writer.save(types, row, input.version(), actor, "EXAM_TYPE");
        var previous = links.byType(row.getId());
        for (long old : previous) {
            if (!input.levelIds().contains(old)) links.remove(row.getId(), old);
        }
        for (long levelId : input.levelIds()) {
            if (!previous.contains(levelId)) links.add(row.getId(), levelId);
        }
        return type(row, links.byType(row.getId()));
    }

    public void validateSelection(long typeId, Long levelId) {
        var row = required(types, typeId);
        if (!row.isEnabled() || !required(brands, row.getBrandId()).isEnabled()
                || !required(languages, row.getLanguageId()).isEnabled())
            throw new ResponseStatusException(CONFLICT, "Inactive exam type");
        var allowed = links.byType(typeId);
        if (levelId == null ? !allowed.isEmpty()
                : !allowed.contains(levelId) || !required(levels, levelId).isEnabled())
            throw new ResponseStatusException(BAD_REQUEST, "Invalid level for this exam type");
    }

    private Label brand(ExamBrand row) {
        return new Label(row.getId(), row.getName(), row.isEnabled(), row.getVersion());
    }

    private Label level(ExamLevel row) {
        return new Label(row.getId(), row.getName(), row.isEnabled(), row.getVersion());
    }

    private Language language(ExamLanguage row) {
        return new Language(row.getId(), row.getCode(), row.names(), row.isEnabled(), row.getVersion());
    }

    private Type type(ExamType row, List<Long> levelIds) {
        return new Type(row.getId(), row.getBrandId(), row.getLanguageId(), row.getName(),
                levelIds, row.isEnabled(), row.getVersion());
    }
}
