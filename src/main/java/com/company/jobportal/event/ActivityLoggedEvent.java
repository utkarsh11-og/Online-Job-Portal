package com.company.jobportal.event;

import com.company.jobportal.model.ActivityLog;

/**
 * Domain event published when an {@link ActivityLog} entry is persisted within an active transaction.
 */
public record ActivityLoggedEvent(ActivityLog activityLog) {
}
