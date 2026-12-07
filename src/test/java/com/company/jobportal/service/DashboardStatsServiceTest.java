package com.company.jobportal.service;

import com.company.jobportal.repository.ActivityLogRepository;
import com.company.jobportal.repository.ApplicationRepository;
import com.company.jobportal.repository.JobListingRepository;
import com.company.jobportal.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DashboardStatsServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private JobListingRepository jobListingRepository;

    @Mock
    private ApplicationRepository applicationRepository;

    @Mock
    private ActivityLogRepository activityLogRepository;

    @InjectMocks
    private DashboardStatsServiceImpl dashboardStatsService;

    @Test
    void getAdminStats_ReturnsComprehensiveMetrics() {
        when(userRepository.countUsersGroupedByRole()).thenReturn(List.of(
                new Object[]{"EMPLOYER", 3L},
                new Object[]{"JOB_SEEKER", 6L},
                new Object[]{"ADMIN", 1L}
        ));

        when(activityLogRepository.countDistinctActiveUsersSince(any(LocalDateTime.class))).thenReturn(4L);
        when(activityLogRepository.countActivitiesSince(any(LocalDateTime.class))).thenReturn(15L);
        when(activityLogRepository.countActionsSince(any(LocalDateTime.class))).thenReturn(List.of(
                new Object[]{"USER_LOGIN", 1L},
                new Object[]{"APPLICATION_SUBMITTED", 1L}
        ));
        when(activityLogRepository.findTimestampsSince(any(LocalDateTime.class)))
                .thenReturn(List.of(LocalDateTime.now(), LocalDateTime.now()));

        when(jobListingRepository.countJobsGroupedByStatus()).thenReturn(List.of(
                new Object[]{"ACTIVE", 6L},
                new Object[]{"INACTIVE", 2L}
        ));
        when(jobListingRepository.countJobsGroupedByApprovalStatus()).thenReturn(List.of(
                new Object[]{"PENDING", 2L},
                new Object[]{"APPROVED", 5L},
                new Object[]{"REJECTED", 1L}
        ));

        when(applicationRepository.countApplicationsGroupedByStatus()).thenReturn(List.of(
                new Object[]{"PENDING", 10L},
                new Object[]{"SHORTLISTED", 4L},
                new Object[]{"ACCEPTED", 2L},
                new Object[]{"REJECTED", 4L}
        ));

        Map<String, Object> stats = dashboardStatsService.getAdminStats();

        assertNotNull(stats);
        assertEquals(10L, stats.get("totalUsers"));
        assertEquals(4L, stats.get("dailyActiveUsers"));
        assertEquals(4L, stats.get("weeklyActiveUsers"));
        assertEquals(15L, stats.get("activitiesToday"));
        assertTrue(stats.containsKey("actionBreakdown"));
        assertTrue(stats.containsKey("activityTrends"));
        assertEquals(8L, stats.get("totalJobs"));
        assertEquals(20L, stats.get("totalApplications"));
    }

    @Test
    void getEmployerStats_ReturnsEmployerSpecificMetrics() {
        when(jobListingRepository.countEmployerJobsGroupedByStatus(5L)).thenReturn(
                Collections.singletonList(new Object[]{"ACTIVE", 1L}));
        when(jobListingRepository.countEmployerJobsGroupedByApprovalStatus(5L)).thenReturn(
                Collections.singletonList(new Object[]{"APPROVED", 1L}));

        when(applicationRepository.countEmployerApplicationsGroupedByStatus(5L)).thenReturn(
                Collections.singletonList(new Object[]{"SHORTLISTED", 1L}));
        when(applicationRepository.countApplicantsPerJobByEmployerId(5L)).thenReturn(
                Collections.singletonList(new Object[]{"Backend Engineer", 1L}));

        Map<String, Object> stats = dashboardStatsService.getEmployerStats(5L);

        assertNotNull(stats);
        assertEquals(1L, stats.get("totalJobs"));
        assertEquals(1L, stats.get("activeJobs"));
        assertEquals(1L, stats.get("totalApplications"));
        assertEquals(1L, stats.get("shortlisted"));
        assertTrue(stats.containsKey("applicantsPerJob"));
    }

    @Test
    void getJobSeekerStats_ReturnsJobSeekerMetrics() {
        when(applicationRepository.countJobSeekerApplicationsGroupedByStatus(8L)).thenReturn(
                Collections.singletonList(new Object[]{"PENDING", 1L}));
        when(jobListingRepository.countByStatusAndApprovalStatus("ACTIVE", "APPROVED")).thenReturn(12L);

        Map<String, Object> stats = dashboardStatsService.getJobSeekerStats(8L);

        assertNotNull(stats);
        assertEquals(1L, stats.get("totalApplied"));
        assertEquals(1L, stats.get("pending"));
        assertEquals(12L, stats.get("availableJobs"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void getAdminStats_UsesConfiguredApplicationClockForDateBoundariesAndTrends() {
        // 2026-06-15T22:30:00Z is 2026-06-16T04:00:00 in Asia/Kolkata (+05:30)
        Clock kolkataClock = Clock.fixed(Instant.parse("2026-06-15T22:30:00Z"), ZoneId.of("Asia/Kolkata"));
        DashboardStatsServiceImpl clockedService = new DashboardStatsServiceImpl(
                userRepository, jobListingRepository, applicationRepository, activityLogRepository, kolkataClock);

        when(userRepository.countUsersGroupedByRole()).thenReturn(Collections.emptyList());
        when(jobListingRepository.countJobsGroupedByStatus()).thenReturn(Collections.emptyList());
        when(jobListingRepository.countJobsGroupedByApprovalStatus()).thenReturn(Collections.emptyList());
        when(applicationRepository.countApplicationsGroupedByStatus()).thenReturn(Collections.emptyList());
        when(activityLogRepository.countDistinctActiveUsersSince(any(LocalDateTime.class))).thenReturn(2L);
        when(activityLogRepository.countActivitiesSince(eq(LocalDateTime.of(2026, 6, 16, 0, 0)))).thenReturn(5L);
        when(activityLogRepository.countActionsSince(any(LocalDateTime.class))).thenReturn(Collections.emptyList());
        when(activityLogRepository.findTimestampsSince(any(LocalDateTime.class)))
                .thenReturn(List.of(LocalDateTime.of(2026, 6, 16, 3, 15)));

        Map<String, Object> stats = clockedService.getAdminStats();

        assertEquals(5L, stats.get("activitiesToday"));
        Map<String, Long> trends = (Map<String, Long>) stats.get("activityTrends");
        assertTrue(trends.containsKey("2026-06-16"), "activityTrends must use applicationClock's local date");
        assertTrue(trends.containsKey("2026-06-10"));
        assertEquals(1L, trends.get("2026-06-16"));
        verify(activityLogRepository).countActivitiesSince(LocalDateTime.of(2026, 6, 16, 0, 0));
    }
}
