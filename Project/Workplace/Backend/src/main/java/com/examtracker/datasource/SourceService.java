package com.examtracker.datasource;

import com.examtracker.common.SupportedScope;
import com.examtracker.admin.AdminMapper;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static com.examtracker.datasource.SourceData.*;
import static org.springframework.http.HttpStatus.*;

@Service
@Validated
@Transactional
@RequiredArgsConstructor
public class SourceService {
    private final SupportedScope supported;
    private final SourceMapper mapper;
    private final SourceTemplates templates;
    private final ObjectMapper json;
    private final AdminMapper audit;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public List<Scope> scopes() { return mapper.scopes(); }

    public Scope saveScope(@Valid ScopeInput input, long actor) {
        var directory = mapper.directory(input.countryId(), input.typeId());
        if (!supported.includes(input.countryId(), input.typeId()) || directory == null || input.enabled() && !directory.active())
            throw new ResponseStatusException(BAD_REQUEST, "Unavailable country or exam");
        var previous = mapper.byPair(input.countryId(), input.typeId());
        int days = input.intervalDays() != null ? input.intervalDays()
                : previous != null ? previous.intervalDays() : mapper.defaultDays();
        if (days < 1) throw new ResponseStatusException(BAD_REQUEST);
        if (previous == null) {
            if (input.version() != null) throw conflict();
            try {
                mapper.createScope(input, days, now(), actor);
            } catch (DuplicateKeyException duplicate) {
                throw conflict();
            }
        } else {
            var current = mapper.lockScope(previous.id());
            if (!Objects.equals(input.version(), current.version())) throw conflict();
            if (input.enabled() && days < mapper.minimumDays(current.id(), now())) throw conflict();
            if (mapper.updateScope(current.id(), input, days, now(), actor) != 1) throw conflict();
        }
        var saved = mapper.byPair(input.countryId(), input.typeId());
        audit.log(actor, "COLLECTION_SCOPE_SAVE", saved.id());
        events.publishEvent(new ScopeChanged(saved, previous != null && previous.enabled()));
        return saved;
    }

    public List<Template> available(long country, long type) {
        if (!supported.includes(country, type)) return List.of();
        var directory = required(mapper.directory(country, type));
        return templates.available(directory.country(), directory.examType());
    }

    public List<TemplateUpdate> updates() {
        var result = new ArrayList<TemplateUpdate>();
        for (var ref : mapper.templateRefs()) {
            var available = templates.find(ref.templateId());
            if (available != null && available.version() > ref.templateVersion()
                    && !Objects.equals(ref.ignoredVersion(), available.version())) {
                result.add(new TemplateUpdate(ref.id(), ref.templateId(), ref.templateVersion(), available.version()));
            }
        }
        return result;
    }

    public List<Detail> list(long scopeId) {
        var scope = required(mapper.scope(scopeId));
        return mapper.plans(scopeId).stream().map(p -> detail(p, scope)).toList();
    }

    public Detail get(long id) {
        var plan = required(mapper.selectById(id));
        return detail(plan, mapper.scope(plan.getScopeId()));
    }

    @Transactional(readOnly = true)
    public Evidence evidence(long id, long version) {
        var plan = get(id);
        if (plan.version() != version || plan.live() == null) throw conflict();
        var live = plan.live();
        var test = live.onlineTest();
        var access = test != null && test.hash().equals(live.hash()) && test.taskId() != null
                ? mapper.access(id, live.hash(), test.taskId()) : null;
        long country = plan.scope().countryId();
        long type = plan.scope().typeId();
        var at = now();
        var review = mapper.firstReview(plan.sourceId(), country, live.hash());
        var examples = plan.verification() == Verification.APPROVED
                ? mapper.examples(plan.sourceId(), country, type, live.hash(), at) : List.<PublicExample>of();
        return new Evidence(id, version, country, type, live.hash(), at, plan.verification(), access, review, examples);
    }

    public Detail create(@Valid Create input, long actor) {
        SourceTemplates.checkUrl(input.sourceUrl());
        var scope = required(mapper.lockScope(input.scopeId()));
        var draft = templates.resolve(input.draft(), directory(scope), scope.id(), null, input.sourceUrl());
        mapper.ensureCitation(input.sourceUrl());
        var plan = new SourcePlan();
        plan.setScopeId(scope.id());
        plan.setSourceId(mapper.citationId(input.sourceUrl()));
        plan.setCreatedBy(actor);
        plan.setUpdatedBy(actor);
        writeDraft(plan, draft, actor);
        try {
            mapper.insert(plan);
        } catch (DuplicateKeyException duplicate) {
            throw conflict();
        }
        audit.log(actor, "SOURCE_CREATE", plan.getId());
        return detail(plan, scope);
    }

    public Detail edit(long id, @Valid Edit input, long actor) {
        var plan = checked(id, input.version());
        var scope = mapper.scope(plan.getScopeId());
        var previous = read(plan.getDraftConfig() == null ? plan.getConfigSnapshot() : plan.getDraftConfig());
        var draft = templates.resolve(input.draft(), directory(scope), scope.id(), previous, mapper.citation(plan.getSourceId()));
        writeDraft(plan, draft, actor);
        return save(plan, "SOURCE_EDIT", actor);
    }

    public Detail discard(long id, long version, long actor) {
        var plan = checked(id, version);
        draft(plan);
        clearDraft(plan);
        return save(plan, "SOURCE_DISCARD", actor);
    }

    public Detail ignore(long id, @Valid Ignore input, long actor) {
        var plan = checked(id, input.version());
        var live = read(plan.getConfigSnapshot());
        var current = live == null ? null : templates.find(live.input().templateId());
        if (current == null || current.version() != input.templateVersion()
                || current.version() <= live.input().templateVersion()) throw conflict();
        plan.setIgnoredVersion(current.version());
        return save(plan, "SOURCE_IGNORE_TEMPLATE", actor);
    }

    public Detail review(long id, @Valid Review input, long actor) {
        var plan = checked(id, input.version());
        var draft = draft(plan);
        if (input.expiresAt() != null && !input.expiresAt().isAfter(now()))
            throw new ResponseStatusException(BAD_REQUEST, "Expired permission");
        mapper.recordPermission(id, draft.targetHash(), input, actor, now());
        long permissionId = mapper.lastId();
        var live = read(plan.getConfigSnapshot());
        var grant = mapper.permission(id, permissionId);
        // A draft may tighten an existing authorization, but cannot silently expand it.
        if (!grant.allows(now())) draft = draft.tested(null);
        if (live != null && live.targetHash().equals(draft.targetHash())) {
            var current = permission(plan, live);
            if (!grant.allows(now()) || grant.minimumDays() > current.minimumDays()
                    || grant.expiresAt() != null && (current.expiresAt() == null
                    || grant.expiresAt().isBefore(current.expiresAt()))) {
                mapper.revokePermission(current.id(), now());
                plan.setEnabled(false);
                plan.setConfigSnapshot(json.writeValueAsString(live.tested(null)));
            }
        }
        plan.setDraftConfig(json.writeValueAsString(draft.reviewed(permissionId)));
        return save(plan, "SOURCE_REVIEW", actor);
    }

    public Detail revoke(long id, long version, long actor) {
        var plan = checked(id, version);
        mapper.revoke(id, now());
        plan.setEnabled(false);
        if (plan.getConfigSnapshot() != null)
            plan.setConfigSnapshot(json.writeValueAsString(read(plan.getConfigSnapshot()).tested(null)));
        if (plan.getDraftConfig() != null)
            plan.setDraftConfig(json.writeValueAsString(draft(plan).tested(null)));
        return save(plan, "SOURCE_REVOKE", actor);
    }

    // Collector boundary. No HTTP endpoint accepts a test result or a client-provided snapshot.
    public Permit onlineTest(long id, long version) {
        var plan = checked(id, version);
        return permit(plan, draft(plan), Purpose.ONLINE_TEST, false);
    }

    public void completeOnlineTest(Permit ticket, Outcome outcome) {
        completeOnlineTest(ticket, outcome, null);
    }

    public void completeOnlineTest(Permit ticket, Outcome outcome, Long taskId) {
        var plan = checked(ticket.planId(), ticket.planVersion());
        var draft = draft(plan);
        if (outcome == null || !ticket.equals(permit(plan, draft, Purpose.ONLINE_TEST, false))) throw conflict();
        var tested = draft.tested(new TestResult(draft.hash(), now(), outcome, taskId));
        plan.setDraftConfig(json.writeValueAsString(tested));
        save(plan, "SOURCE_ONLINE_TEST", null);
    }

    public Detail publish(long id, long version, long actor) {
        var plan = checked(id, version);
        var draft = draft(plan);
        var permit = permit(plan, draft, Purpose.ONLINE_TEST, true);
        plan.setConfigSnapshot(plan.getDraftConfig());
        plan.setLiveHash(draft.hash());
        plan.setLivePermissionId(draft.permissionId());
        plan.setIgnoredVersion(null);
        clearDraft(plan);
        var state = draft.onlineTest().outcome() == Outcome.CONFIRMED_EMPTY
                ? Verification.PENDING_FIRST_RECORD : Verification.PENDING_REVIEW;
        mapper.verifyScope(plan.getSourceId(), permit.countryId(), draft.hash(), state, now());
        return save(plan, "SOURCE_PUBLISH", actor);
    }

    public Detail enable(long id, @Valid Switch change, long actor) {
        var plan = checked(id, change.version());
        if (change.enabled()) permit(plan, read(plan.getConfigSnapshot()), Purpose.COLLECTION, true);
        plan.setEnabled(change.enabled());
        return save(plan, change.enabled() ? "SOURCE_ENABLE" : "SOURCE_DISABLE", actor);
    }

    public Permit active(long id) {
        var plan = required(mapper.selectById(id));
        if (!plan.isEnabled()) throw conflict();
        return permit(plan, read(plan.getConfigSnapshot()), Purpose.COLLECTION, true);
    }

    private Permit permit(SourcePlan plan, Snapshot config, Purpose purpose, boolean requireTest) {
        var scope = mapper.lockScope(plan.getScopeId());
        if (mapper.lockVersion(plan.getId()) != plan.getVersion() || !scope.enabled() || config == null)
            throw conflict();
        var directory = directory(scope);
        if (!directory.active() || !SourceTemplates.matchesExam(config.settings(), directory)
                || !templates.currentTarget(scope.id(), config)) throw conflict();
        var grant = permission(plan, config);
        if (grant == null || !grant.allows(now()) || !grant.targetHash().equals(config.targetHash())
                || scope.intervalDays() < grant.minimumDays()) throw conflict();
        var test = config.onlineTest();
        if (requireTest && (test == null || !config.hash().equals(test.hash())
                || test.outcome() == null || test.outcome() == Outcome.FAILED)) throw conflict();
        return new Permit(purpose, plan.getId(), plan.getVersion(), scope.version(), plan.getSourceId(), scope.countryId(),
                scope.typeId(), scope.intervalDays(), config.settings(), config.hash(), grant.id(), grant.minimumDays());
    }

    private Detail detail(SourcePlan plan, Scope scope) {
        var live = read(plan.getConfigSnapshot());
        var draft = read(plan.getDraftConfig());
        var origin = live == null ? draft : live;
        var template = origin == null ? null : templates.find(origin.input().templateId());
        var state = live == null ? null : mapper.verification(plan.getSourceId(), scope.countryId(), live.hash());
        return new Detail(plan.getId(), plan.getSourceId(), mapper.citation(plan.getSourceId()), scope,
                plan.isEnabled(), live, draft, plan.getDraftBy(), plan.getDraftAt(),
                permission(plan, live), permission(plan, draft), state, template,
                plan.getIgnoredVersion(), plan.getVersion());
    }

    private Permission permission(SourcePlan plan, Snapshot config) {
        return config == null || config.permissionId() == null ? null
                : mapper.permission(plan.getId(), config.permissionId());
    }

    private SourceMapper.Directory directory(Scope scope) {
        if (!supported.includes(scope.countryId(), scope.typeId())) throw new ResponseStatusException(BAD_REQUEST);
        return required(mapper.directory(scope.countryId(), scope.typeId()));
    }

    private SourcePlan checked(long id, long version) {
        var plan = required(mapper.selectById(id));
        if (plan.getVersion() != version) throw conflict();
        return plan;
    }

    private Detail save(SourcePlan plan, String action, Long actor) {
        if (actor != null) plan.setUpdatedBy(actor);
        if (mapper.updateById(plan) != 1) throw conflict();
        audit.log(actor, action, plan.getId());
        var saved = detail(plan, mapper.scope(plan.getScopeId()));
        events.publishEvent(new PlanChanged(saved, action));
        return saved;
    }

    private Snapshot read(String value) {
        return value == null ? null : json.readValue(value, Snapshot.class);
    }

    private Snapshot draft(SourcePlan plan) {
        if (plan.getDraftConfig() == null) throw conflict();
        return read(plan.getDraftConfig());
    }

    private void writeDraft(SourcePlan plan, Snapshot draft, long actor) {
        plan.setDraftConfig(json.writeValueAsString(draft));
        plan.setDraftBy(actor);
        plan.setDraftAt(now());
    }

    private static void clearDraft(SourcePlan plan) {
        plan.setDraftConfig(null);
        plan.setDraftBy(null);
        plan.setDraftAt(null);
    }

    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MILLIS); }

    private static <T> T required(T value) {
        if (value == null) throw new ResponseStatusException(NOT_FOUND);
        return value;
    }

    private static ResponseStatusException conflict() {
        return new ResponseStatusException(CONFLICT, "Check scope, version, permission and online verification");
    }
}
