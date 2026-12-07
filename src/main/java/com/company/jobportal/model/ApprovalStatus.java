package com.company.jobportal.model;

import java.util.Locale;

/**
 * Valid moderation approval statuses and transitions for {@link JobListing}.
 */
public enum ApprovalStatus {
    PENDING,
    APPROVED,
    REJECTED;

    public static ApprovalStatus parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Approval status is required");
        }
        try {
            return ApprovalStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid approval status: " + raw);
        }
    }

    public boolean canAdminTransitionTo(ApprovalStatus target) {
        return this == PENDING && (target == APPROVED || target == REJECTED);
    }
}
