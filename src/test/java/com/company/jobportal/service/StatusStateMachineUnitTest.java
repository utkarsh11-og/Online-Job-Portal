package com.company.jobportal.service;

import com.company.jobportal.model.ApplicationStatus;
import com.company.jobportal.model.ApprovalStatus;
import com.company.jobportal.model.JobStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StatusStateMachineUnitTest {

    @Test
    void jobStatus_ValidationsAndTransitions() {
        assertEquals(JobStatus.ACTIVE, JobStatus.parse(" active "));
        assertEquals(JobStatus.INACTIVE, JobStatus.parse("Inactive"));
        assertEquals(JobStatus.FILLED, JobStatus.parse("FILLED"));

        assertThrows(IllegalArgumentException.class, () -> JobStatus.parse(null));
        assertThrows(IllegalArgumentException.class, () -> JobStatus.parse("  "));
        assertThrows(IllegalArgumentException.class, () -> JobStatus.parse("PAUSED"));

        assertTrue(JobStatus.ACTIVE.canTransitionTo(JobStatus.INACTIVE));
        assertTrue(JobStatus.ACTIVE.canTransitionTo(JobStatus.FILLED));
        assertTrue(JobStatus.INACTIVE.canTransitionTo(JobStatus.ACTIVE));
        assertTrue(JobStatus.INACTIVE.canTransitionTo(JobStatus.FILLED));
        assertTrue(JobStatus.FILLED.canTransitionTo(JobStatus.ACTIVE));
        assertFalse(JobStatus.FILLED.canTransitionTo(JobStatus.INACTIVE));
    }

    @Test
    void approvalStatus_ValidationsAndTransitions() {
        assertEquals(ApprovalStatus.PENDING, ApprovalStatus.parse("pending"));
        assertEquals(ApprovalStatus.APPROVED, ApprovalStatus.parse("APPROVED"));
        assertEquals(ApprovalStatus.REJECTED, ApprovalStatus.parse(" rejected "));

        assertThrows(IllegalArgumentException.class, () -> ApprovalStatus.parse(null));
        assertThrows(IllegalArgumentException.class, () -> ApprovalStatus.parse(""));
        assertThrows(IllegalArgumentException.class, () -> ApprovalStatus.parse("UNKNOWN"));

        assertTrue(ApprovalStatus.PENDING.canAdminTransitionTo(ApprovalStatus.APPROVED));
        assertTrue(ApprovalStatus.PENDING.canAdminTransitionTo(ApprovalStatus.REJECTED));
        assertFalse(ApprovalStatus.APPROVED.canAdminTransitionTo(ApprovalStatus.PENDING));
        assertFalse(ApprovalStatus.APPROVED.canAdminTransitionTo(ApprovalStatus.REJECTED));
        assertFalse(ApprovalStatus.REJECTED.canAdminTransitionTo(ApprovalStatus.APPROVED));
        assertFalse(ApprovalStatus.REJECTED.canAdminTransitionTo(ApprovalStatus.PENDING));
    }

    @Test
    void applicationStatus_ValidationsTerminalFlagsAndEmployerTransitions() {
        assertEquals(ApplicationStatus.PENDING, ApplicationStatus.parse("pending"));
        assertEquals(ApplicationStatus.REVIEWED, ApplicationStatus.parse("Reviewed"));
        assertEquals(ApplicationStatus.SHORTLISTED, ApplicationStatus.parse("SHORTLISTED"));
        assertEquals(ApplicationStatus.ACCEPTED, ApplicationStatus.parse(" accepted "));
        assertEquals(ApplicationStatus.REJECTED, ApplicationStatus.parse("REJECTED"));

        assertThrows(IllegalArgumentException.class, () -> ApplicationStatus.parse(null));
        assertThrows(IllegalArgumentException.class, () -> ApplicationStatus.parse(" "));
        assertThrows(IllegalArgumentException.class, () -> ApplicationStatus.parse("HIRED"));

        assertFalse(ApplicationStatus.PENDING.isTerminal());
        assertFalse(ApplicationStatus.REVIEWED.isTerminal());
        assertFalse(ApplicationStatus.SHORTLISTED.isTerminal());
        assertTrue(ApplicationStatus.ACCEPTED.isTerminal());
        assertTrue(ApplicationStatus.REJECTED.isTerminal());

        // All 9 allowed employer transitions
        assertTrue(ApplicationStatus.PENDING.canEmployerTransitionTo(ApplicationStatus.REVIEWED));
        assertTrue(ApplicationStatus.PENDING.canEmployerTransitionTo(ApplicationStatus.SHORTLISTED));
        assertTrue(ApplicationStatus.PENDING.canEmployerTransitionTo(ApplicationStatus.ACCEPTED));
        assertTrue(ApplicationStatus.PENDING.canEmployerTransitionTo(ApplicationStatus.REJECTED));

        assertTrue(ApplicationStatus.REVIEWED.canEmployerTransitionTo(ApplicationStatus.SHORTLISTED));
        assertTrue(ApplicationStatus.REVIEWED.canEmployerTransitionTo(ApplicationStatus.ACCEPTED));
        assertTrue(ApplicationStatus.REVIEWED.canEmployerTransitionTo(ApplicationStatus.REJECTED));
        assertFalse(ApplicationStatus.REVIEWED.canEmployerTransitionTo(ApplicationStatus.PENDING));

        assertTrue(ApplicationStatus.SHORTLISTED.canEmployerTransitionTo(ApplicationStatus.ACCEPTED));
        assertTrue(ApplicationStatus.SHORTLISTED.canEmployerTransitionTo(ApplicationStatus.REJECTED));
        assertFalse(ApplicationStatus.SHORTLISTED.canEmployerTransitionTo(ApplicationStatus.PENDING));
        assertFalse(ApplicationStatus.SHORTLISTED.canEmployerTransitionTo(ApplicationStatus.REVIEWED));

        // Terminal states cannot be modified by ordinary employer
        for (ApplicationStatus target : ApplicationStatus.values()) {
            assertFalse(ApplicationStatus.ACCEPTED.canEmployerTransitionTo(target));
            assertFalse(ApplicationStatus.REJECTED.canEmployerTransitionTo(target));
        }
    }
}
