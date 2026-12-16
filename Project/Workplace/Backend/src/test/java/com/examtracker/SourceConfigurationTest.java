package com.examtracker;

import com.examtracker.admin.AdminService;
import com.examtracker.datasource.SourceService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.util.*;

import static com.examtracker.datasource.SourceData.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "examtracker.collection.enabled=false")
@EnabledIfEnvironmentVariable(named = "EXAMTRACKER_TEST_DB", matches = "true")
@Transactional
class SourceConfigurationTest extends SessionFixture {
    @Autowired SourceService sources;
    @Autowired WebApplicationContext context;
    @Autowired AdminService admins;
    private Scope scope;
    private Detail plan;
    private final Draft defaults = new Draft("Official", null, "fixture", 2, null);

    @BeforeEach
    void prepare() {
        scope = sources.saveScope(new ScopeInput(country, type, null, true, null), actor);
        plan = sources.create(new Create(scope.id(), source, defaults), actor);
    }

    private void blocked(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode().value()).isEqualTo(409));
    }

    private void review(boolean display) {
        plan = sources.review(plan.id(), new Review(plan.version(), true, true, true, display,
                "Isolated fixture", "DE only", 3, null), actor);
    }

    private void testOnline(Outcome outcome) {
        var permit = sources.onlineTest(plan.id(), plan.version());
        sources.completeOnlineTest(permit, outcome);
        plan = sources.get(plan.id());
    }

    private void publish(Outcome outcome) {
        review(true);
        testOnline(outcome);
        plan = sources.publish(plan.id(), plan.version(), actor);
        plan = sources.enable(plan.id(), new Switch(plan.version(), true), actor);
    }

    private void edit(Settings patch) {
        plan = sources.edit(plan.id(), new Edit(plan.version(),
                new Draft("Revised", "note", "fixture", 2, patch)), actor);
    }

    @Test
    void citationAndIncompletePermissionsNeverAuthorizeAccessOrPublication() {
        assertThat(scope.intervalDays()).isEqualTo(7);
        assertThat(plan.enabled()).isFalse();
        assertThat(plan.live()).isNull();
        assertThat(sources.list(scope.id())).hasSize(1);
        blocked(() -> sources.active(plan.id()));
        blocked(() -> sources.onlineTest(plan.id(), plan.version()));
        blocked(() -> sources.enable(plan.id(), new Switch(plan.version(), true), actor));
        review(false);
        blocked(() -> sources.onlineTest(plan.id(), plan.version()));
        review(true);
        blocked(() -> sources.publish(plan.id(), plan.version(), actor));
        testOnline(Outcome.FAILED);
        blocked(() -> sources.publish(plan.id(), plan.version(), actor));
        assertThat(sources.get(plan.id()).live()).isNull();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM source_verification", Long.class)).isZero();
    }

    @Test
    void missingPolicyIsRestrictedVersionedAndCanReturnToInheritance() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var owner = org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                .user(new com.examtracker.security.AdminPrincipal(accounts.superAdmin()));
        var editor = org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                .user("editor").roles("ADMIN");
        String path = "/api/v1/admin/settings/missing";
        String specific = path+"/sources/"+plan.id();
        String edit = """
                {"version":0,"values":{"percent":50,"minimum":8,"absolute":80}}
                """;
        mvc.perform(get(path).with(editor)).andExpect(status().isForbidden());
        mvc.perform(put(specific).with(editor).with(csrf()).contentType("application/json").content(edit))
                .andExpect(status().isForbidden());
        mvc.perform(put(path).with(owner).with(csrf()).contentType("application/json").content(edit.replace("50","101")))
                .andExpect(status().isBadRequest());
        mvc.perform(put(path).with(owner).with(csrf()).contentType("application/json").content(edit))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        mvc.perform(put(path).with(owner).with(csrf()).contentType("application/json").content(edit))
                .andExpect(status().isConflict());
        mvc.perform(get(specific).with(owner)).andExpect(jsonPath("$.effective.minimum").value(8));
        mvc.perform(put(specific).with(owner).with(csrf()).contentType("application/json").content(edit.replace("50","25")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.effective.percent").value(25));
        mvc.perform(put(specific).with(owner).with(csrf()).contentType("application/json").content(edit))
                .andExpect(status().isConflict());
        mvc.perform(put(specific).with(owner).with(csrf()).contentType("application/json")
                .content("{\"version\":1}")).andExpect(status().isBadRequest());
        mvc.perform(put(specific).with(owner).with(csrf()).contentType("application/json")
                .content("{\"version\":1,\"values\":null}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.effective.percent").value(50)).andExpect(jsonPath("$.values").isEmpty());
    }

    @Test
    void labelRulesAreCheckedBeforeAccessAndChangesRequireOnlineTesting() {
        publish(Outcome.RECORDS);
        for (String mode : List.of("GOETHE", "UNKNOWN")) {
            var patch = new Settings(null,null,null,Map.of("examLabelMode",mode),null,null);
            assertThatThrownBy(() -> edit(patch)).isInstanceOfSatisfying(ResponseStatusException.class,
                    e -> assertThat(e.getStatusCode().value()).isEqualTo(400));
        }
        edit(new Settings(null,null,null,Map.of("examLabelMode","IELTS"),null,null));
        assertThat(plan.draft().onlineTest()).isNull();
        assertThat(plan.live().hash()).isNotEqualTo(plan.draft().hash());
        blocked(() -> sources.publish(plan.id(),plan.version(),actor));
        assertThat(sources.active(plan.id()).hash()).isEqualTo(plan.live().hash());
    }

    @Test
    void customSourceNeedsNoTemplateAndSharesNeitherApprovalsNorTests() {
        var custom = new Draft("Independent", null, null, null,
                new Settings("https://example.org/other?country=DE", "DE", Format.JSON,
                        Map.of("rows", "sessions"), "uuuu-MM-dd", null));
        var input = new Create(scope.id(), source + "/other", custom);
        var other = sources.create(input, actor);
        assertThat(other.availableTemplate()).isNull();
        assertThat(sources.get(other.id()).draft().settings()).isEqualTo(custom.custom());
        assertThat(sources.list(scope.id())).hasSize(2);
        publish(Outcome.RECORDS);
        assertThat(sources.updates()).isEmpty();
        blocked(() -> sources.onlineTest(other.id(), other.version()));
        blocked(() -> sources.create(input, actor));
    }

    @Test
    void publishPreservesEarlierLiveSnapshotWhileEditingAndRequiresRetestOnlyForRelevantChanges() {
        publish(Outcome.RECORDS);
        assertThat(plan.draft()).isNull();
        assertThat(plan.verification()).isEqualTo(Verification.PENDING_REVIEW);
        var hash = plan.live().hash();
        edit(null);
        assertThat(plan.draft().onlineTest()).isNotNull();
        plan = sources.publish(plan.id(), plan.version(), actor);
        assertThat(plan.live().hash()).isEqualTo(hash);
        edit(new Settings(null, null, null, Map.of("date", "span"), null, null));
        assertThat(plan.draftPermission()).isNotNull();
        assertThat(plan.draft().onlineTest()).isNull();
        assertThat(sources.active(plan.id()).hash()).isEqualTo(hash);
        blocked(() -> sources.publish(plan.id(), plan.version(), actor));
        edit(new Settings("https://example.org/changed", null, null, null, null, null));
        assertThat(plan.draftPermission()).isNull();
        blocked(() -> sources.onlineTest(plan.id(), plan.version()));
        plan = sources.discard(plan.id(), plan.version(), actor);
        assertThat(plan.draftAt()).isNull();
        assertThat(sources.get(plan.id()).draft()).isNull();
        assertThat(sources.active(plan.id()).hash()).isEqualTo(hash);
    }

    @Test
    void templateUpgradeIsOptionalAndIgnoringItDoesNotReplaceLiveConfiguration() {
        publish(Outcome.RECORDS);
        var hash = plan.live().hash();
        db.update("UPDATE source_plan SET config_snapshot=JSON_SET(config_snapshot,'$.input.templateVersion',1)");
        assertThat(sources.updates()).containsExactly(new TemplateUpdate(plan.id(), "fixture", 1, 2));
        plan = sources.ignore(plan.id(), new Ignore(plan.version(), 2), actor);
        assertThat(sources.updates()).isEmpty();
        assertThat(plan.live().input().templateVersion()).isOne();
        assertThat(sources.active(plan.id()).hash()).isEqualTo(hash);
        edit(null);
        assertThat(plan.draft().input().templateVersion()).isEqualTo(2);
        assertThat(plan.live().input().templateVersion()).isOne();
    }

    @Test
    void denyingAnExistingTargetStopsCollectionEvenIfDraftIsDiscarded() {
        publish(Outcome.RECORDS);
        edit(null);
        var live = sources.active(plan.id());
        assertThat(live.purpose()).isEqualTo(Purpose.COLLECTION);
        blocked(() -> sources.completeOnlineTest(live, Outcome.RECORDS));
        review(false);
        assertThat(plan.enabled()).isFalse();
        assertThat(plan.livePermission().revokedAt()).isNotNull();
        plan = sources.discard(plan.id(), plan.version(), actor);
        blocked(() -> sources.enable(plan.id(), new Switch(plan.version(), true), actor));
        edit(null);
        review(true);
        blocked(() -> sources.publish(plan.id(), plan.version(), actor));
    }

    @Test
    void concurrentChangesInvalidateOldActionsAndResults() {
        review(true);
        var permit = sources.onlineTest(plan.id(), plan.version());
        edit(null);
        blocked(() -> sources.discard(plan.id(), permit.planVersion(), actor));
        blocked(() -> sources.completeOnlineTest(permit, Outcome.RECORDS));
        var current = sources.onlineTest(plan.id(), plan.version());
        sources.saveScope(new ScopeInput(country, type, 14, true, scope.version()), actor);
        blocked(() -> sources.completeOnlineTest(current, Outcome.RECORDS));
        assertThat(sources.get(plan.id()).draft().onlineTest()).isNull();
    }

    @Test
    void confirmedEmptyNeverGrantsDisplayAndFirstRecordsEnterReview() {
        publish(Outcome.CONFIRMED_EMPTY);
        assertThat(plan.verification()).isEqualTo(Verification.PENDING_FIRST_RECORD);
        assertThat(sources.active(plan.id()).intervalDays()).isEqualTo(7);
        edit(null);
        testOnline(Outcome.RECORDS);
        plan = sources.publish(plan.id(), plan.version(), actor);
        assertThat(plan.verification()).isEqualTo(Verification.PENDING_REVIEW);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM source_verification", Long.class)).isOne();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM exam_session", Long.class)).isZero();
    }

    @Test
    void limitsExpiryAndRevocationApplyToRunningConfigurations() {
        publish(Outcome.RECORDS);
        blocked(() -> sources.saveScope(new ScopeInput(country, type, 2, true, scope.version()), actor));
        edit(null);
        var permit = sources.onlineTest(plan.id(), plan.version());
        plan = sources.revoke(plan.id(), plan.version(), actor);
        assertThat(plan.livePermission().revokedAt()).isNotNull();
        blocked(() -> sources.completeOnlineTest(permit, Outcome.RECORDS));
        blocked(() -> sources.active(plan.id()));
        blocked(() -> sources.enable(plan.id(), new Switch(plan.version(), true), actor));
        assertThatThrownBy(() -> sources.review(plan.id(), new Review(plan.version(), true, true, true, true,
                "test", "DE only", 1, Instant.EPOCH), actor)).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void switchingScopeOffHidesManualResultsUntilRecheckedWhileKeepingAdministrativeData() {
        var exam = service.save(null, schedule(city, center, null, day, null, source), actor);
        assertThat(visible()).isOne();
        scope = sources.saveScope(new ScopeInput(country, type, 7, false, scope.version()), actor);
        assertThat(visible()).isZero();
        assertThat(service.get(exam.id()).data().published()).isTrue();
        db.update("UPDATE exam_session_source SET last_verified_at='2020-01-01'");
        scope = sources.saveScope(new ScopeInput(country, type, 7, true, scope.version()), actor);
        assertThat(visible()).isZero();
        db.update("UPDATE exam_session_source SET last_verified_at=?", scope.recheckAfter());
        assertThat(visible()).isOne();
    }

    @Test
    void automaticResultsRequireTheMatchingApprovedScopeAndCurrentPermission() {
        publish(Outcome.RECORDS);
        service.save(null, schedule(city, center, null, day, null, source), actor);
        db.update("UPDATE exam_session SET entry_type='AUTOMATIC'");
        db.update("UPDATE exam_session_source SET verification_id=(SELECT id FROM source_verification)");
        assertThat(visible()).isZero();
        db.update("UPDATE source_verification SET state='APPROVED'");
        assertThat(visible()).isOne();
        db.update("UPDATE source_permission SET expires_at='2020-01-01'");
        blocked(() -> sources.active(plan.id()));
        assertThat(visible()).isZero();
    }

    private long visible() {
        return db.queryForObject("SELECT COUNT(*) FROM visible_exam", Long.class);
    }

    @Test
    void ordinaryAdministratorCanSelfReviewButCannotSupplyTestSuccess() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String root = "/api/v1/admin/sources/" + plan.id();
        mvc.perform(get(root)).andExpect(status().isUnauthorized());
        mvc.perform(get(root + "/dispatch")).andExpect(status().isUnauthorized());
        String temporary = UUID.randomUUID().toString();
        var admin = admins.create(actor, "editor", temporary);
        String password = UUID.randomUUID().toString();
        admins.change(admin.id(), admin.version(), temporary, password);
        var session = (MockHttpSession) mvc.perform(post("/api/v1/auth/login").with(csrf())
                .param("username", admin.username()).param("password", password))
                .andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
        mvc.perform(get(root).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.draft.input.name").value("Official"));
        mvc.perform(get(root + "/dispatch").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.processorReady").value(false))
                .andExpect(jsonPath("$.state.recent").isEmpty());
        mvc.perform(post(root + "/dispatch/ONLINE_TEST").session(session)).andExpect(status().isForbidden());
        mvc.perform(post(root + "/dispatch/ONLINE_TEST").session(session).with(csrf())
                .contentType("application/json").content("{\"version\":0}"))
                .andExpect(status().isServiceUnavailable());
        mvc.perform(post(root + "/review").session(session)).andExpect(status().isForbidden());
        mvc.perform(post(root + "/review").session(session).with(csrf()).contentType("application/json").content("""
                {"version":0,"access":true,"extract":true,"storage":true,"display":true,
                 "evidence":"isolated","restrictions":"DE only","minimumDays":2}
                """)).andExpect(status().isOk()).andExpect(jsonPath("$.draftPermission.reviewedBy").value(admin.id()));
        mvc.perform(post(root + "/publish").session(session).with(csrf()).contentType("application/json").content("""
                {"version":1,"onlineTest":{"outcome":"RECORDS"}}
                """)).andExpect(status().isConflict());
    }
}
