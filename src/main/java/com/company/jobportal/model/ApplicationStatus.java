package com.company.jobportal.model;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Valid workflow statuses and state-machine transitions for {@link Application}.
 */
public enum ApplicationStatus {
    PENDING,
    REVIEWED,
    SHORTLISTED,
    ACCEPTED,
    REJECTED;

    private static final Map<ApplicationStatus, Set<ApplicationStatus>> EMPLOYER_TRANSITIONS = Map.of(
            PENDING, EnumSet.of(REVIEWED, SHORTLISTED, ACCEPTED, REJECTED),
            REVIEWED, EnumSet.of(SHORTLISTED, ACCEPTED, REJECTED),
            SHORTLISTED, EnumSet.of(ACCEPTED, REJECTED),
            ACCEPTED, Set.of(),
            REJECTED, Set.of()
    );

    public static ApplicationStatus parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Application status is required");
        }
        try {
            return ApplicationStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid application status: " + raw);
        }
    }

    public boolean isTerminal() {
        return this == ACCEPTED || this == REJECTED;
    }

    public boolean canEmployerTransitionTo(ApplicationStatus target) {
        return EMPLOYER_TRANSITIONS.getOrDefault(this, Set.of()).contains(target);
    }
}
