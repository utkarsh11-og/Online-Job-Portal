package com.company.jobportal.model;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Valid lifecycle statuses and allowed transitions for {@link JobListing}.
 */
public enum JobStatus {
    ACTIVE,
    INACTIVE,
    FILLED;

    private static final Map<JobStatus, Set<JobStatus>> ALLOWED_TRANSITIONS = Map.of(
            ACTIVE, EnumSet.of(INACTIVE, FILLED),
            INACTIVE, EnumSet.of(ACTIVE, FILLED),
            FILLED, EnumSet.of(ACTIVE)
    );

    public static JobStatus parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Job status is required");
        }
        try {
            return JobStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid job status: " + raw);
        }
    }

    public boolean canTransitionTo(JobStatus target) {
        return ALLOWED_TRANSITIONS.getOrDefault(this, Set.of()).contains(target);
    }
}
