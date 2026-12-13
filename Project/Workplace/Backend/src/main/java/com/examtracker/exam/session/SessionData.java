package com.examtracker.exam.session;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.List;

public final class SessionData {
    private SessionData() {}

    public enum Status { SCHEDULED, POSTPONED, CANCELLED, RESCHEDULED }
    public enum Opening { FIXED_DATE, NOT_ANNOUNCED, ROLLING, ALREADY_OPEN, CONTACT_CENTER, UNKNOWN }
    public enum Method { ONLINE, EMAIL, IN_PERSON, PHONE, POSTAL, OTHER, UNKNOWN }

    public record Window(@NotBlank @Pattern(regexp = "[A-Za-z0-9_.-]{1,64}") String slotKey,
                         @NotBlank @Size(max = 128) String label, @NotNull Opening openingMode,
                         LocalDate startDate, LocalTime startTime, String timezone,
                         @NotNull Method method, @Size(max = 1024) String address, boolean inheritable) {}

    public record Input(@Positive long typeId, @Positive Long levelId, @Positive long countryId,
                        @Positive Long cityId, @Positive Long centerId, @Positive Long parentSessionId,
                        @NotNull LocalDate examDateStart, LocalDate examDateEnd, String timezone,
                        @NotNull Status status, @NotNull Boolean published,
                        @NotEmpty @Size(max = 50) List<@NotBlank @Size(max = 1024) String> sourceUrls,
                        @NotNull @Size(max = 100) List<@NotNull @Valid Window> windows, @PositiveOrZero Long version) {}

    public record Detail(long id, Input data, String entryType, Instant updatedAt, Instant archiveAt) {}
    public record Revision(long version, Long actorId, Instant createdAt, String snapshot) {}
}
