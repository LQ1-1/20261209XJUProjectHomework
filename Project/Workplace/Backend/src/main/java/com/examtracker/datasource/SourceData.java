package com.examtracker.datasource;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.*;

public final class SourceData {
    private SourceData() {}

    public enum Format { HTML, JSON, ADAPTER }
    public enum Purpose { ONLINE_TEST, COLLECTION }
    public enum Outcome { RECORDS, CONFIRMED_EMPTY, FAILED }
    public enum Verification { PENDING_FIRST_RECORD, PENDING_REVIEW, APPROVED }

    public record ScopeInput(@Positive long countryId, @Positive long typeId, @Positive Integer intervalDays,
                             @NotNull Boolean enabled, @PositiveOrZero Long version) {}
    public record Scope(long id, long countryId, long typeId, int intervalDays, boolean enabled,
                        Instant recheckAfter, long version) {}
    public record Settings(@Size(max=1024) String requestUrl, @Size(max=200) String countryFilter,
                           Format format, @Size(max=100) Map<@NotBlank @Size(max=80) String,
                           @NotBlank @Size(max=1024) String> rules, @Size(max=100) String datePattern,
                           @Size(max=64) String timezone) {
        public Settings {
            if (rules != null) rules = Collections.unmodifiableMap(new TreeMap<>(rules));
        }
    }
    public record Template(@NotBlank @Pattern(regexp="[a-z0-9._-]{1,100}") String id, @Positive int version,
                           @NotEmpty Set<@Pattern(regexp="[A-Z]{2}") String> countries,
                           @NotEmpty Set<@NotBlank String> examTypes, @Valid @NotNull Settings defaults) {}
    public record Draft(@NotBlank @Size(max=160) String name, @Size(max=1000) String remarks,
                        @Size(max=100) String templateId, @Positive Integer templateVersion,
                        @Valid Settings custom) {}
    public record Create(@Positive long scopeId, @NotBlank @Size(max=1024) String sourceUrl,
                         @NotNull @Valid Draft draft) {}
    public record Edit(@NotNull @PositiveOrZero Long version, @Valid @NotNull Draft draft) {}
    public record Revision(@NotNull @PositiveOrZero Long version) {}
    public record Switch(@NotNull @PositiveOrZero Long version, @NotNull Boolean enabled) {}
    public record Ignore(@NotNull @PositiveOrZero Long version, @Positive int templateVersion) {}
    public record Review(@NotNull @PositiveOrZero Long version, @NotNull Boolean access,
                         @NotNull Boolean extract, @NotNull Boolean storage, @NotNull Boolean display,
                         @NotBlank @Size(max=2000) String evidence, @NotBlank @Size(max=2000) String restrictions,
                         @Positive int minimumDays, Instant expiresAt) {}
    public record Permission(long id, long planId, String targetHash, boolean access, boolean extract,
                             boolean storage, boolean display, String evidence, String restrictions,
                             int minimumDays, Instant expiresAt, long reviewedBy, Instant reviewedAt, Instant revokedAt) {
        boolean allows(Instant now) {
            return access && extract && storage && display && revokedAt == null
                    && (expiresAt == null || expiresAt.isAfter(now));
        }
    }
    public record TestResult(String hash, Instant testedAt, Outcome outcome, Long taskId) {}
    public record AccessRecord(long taskId, long requestId, int httpStatus, long permissionId, Instant finishedAt) {}
    public record FirstReview(long taskId, Long batchId, String status, String result, Instant resolvedAt,
                              Long resolvedBy, Integer validRows, Integer issueRows) {}
    public record PublicExample(long sessionId, java.time.LocalDate examDate, long total) {}
    public record Evidence(long planId, long version, long countryId, long typeId, String configHash,
                           Instant checkedAt, Verification verification, AccessRecord access,
                           FirstReview firstReview, List<PublicExample> examples) {}
    public record Snapshot(Draft input, Settings settings, String targetHash, String hash,
                           Long permissionId, TestResult onlineTest) {
        Snapshot reviewed(Long id) {
            return new Snapshot(input, settings, targetHash, hash, id, onlineTest);
        }
        Snapshot tested(TestResult result) {
            return new Snapshot(input, settings, targetHash, hash, permissionId, result);
        }
    }
    public record Detail(long id, long sourceId, String sourceUrl, Scope scope, boolean enabled,
                         Snapshot live, Snapshot draft, Long draftBy, Instant draftAt,
                         Permission livePermission, Permission draftPermission, Verification verification,
                         Template availableTemplate, Integer ignoredVersion, long version) {}
    public record TemplateUpdate(long planId, String templateId, int currentVersion, int availableVersion) {}
    public record Permit(Purpose purpose, long planId, long planVersion, long scopeVersion, long sourceId, long countryId,
                         long typeId, int intervalDays, Settings settings, String hash, long permissionId, int minimumDays) {}

    public record PlanChanged(Detail plan, String action) {}
    public record ScopeChanged(Scope scope, boolean previouslyEnabled) {}
}
