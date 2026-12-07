package com.company.jobportal.service;

import com.company.jobportal.repository.ActivityLogRepository;
import com.company.jobportal.repository.ApplicationRepository;
import com.company.jobportal.repository.JobListingRepository;
import com.company.jobportal.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class DashboardStatsServiceImpl implements DashboardStatsService {
    private final UserRepository userRepository;
    private final JobListingRepository jobListingRepository;
    private final ApplicationRepository applicationRepository;
    private final ActivityLogRepository activityLogRepository;
    private final Clock applicationClock;

    public DashboardStatsServiceImpl(UserRepository userRepository,
                                     JobListingRepository jobListingRepository,
                                     ApplicationRepository applicationRepository,
                                     ActivityLogRepository activityLogRepository) {
        this(userRepository, jobListingRepository, applicationRepository, activityLogRepository, Clock.systemDefaultZone());
    }

    @Autowired
    public DashboardStatsServiceImpl(UserRepository userRepository,
                                     JobListingRepository jobListingRepository,
                                     ApplicationRepository applicationRepository,
                                     ActivityLogRepository activityLogRepository,
                                     Clock applicationClock) {
        this.userRepository = userRepository;
        this.jobListingRepository = jobListingRepository;
        this.applicationRepository = applicationRepository;
        this.activityLogRepository = activityLogRepository;
        this.applicationClock = applicationClock != null ? applicationClock : Clock.systemDefaultZone();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Object> getAdminStats() {
        Map<String, Object> stats = new HashMap<>();

        Map<String, Long> userCounts = toCountMap(userRepository.countUsersGroupedByRole());
        long totalUsers = userCounts.values().stream().mapToLong(Long::longValue).sum();
        stats.put("totalUsers", totalUsers);
        stats.put("totalEmployers", userCounts.getOrDefault("EMPLOYER", 0L));
        stats.put("totalJobSeekers", userCounts.getOrDefault("JOB_SEEKER", 0L));
        stats.put("totalAdmins", userCounts.getOrDefault("ADMIN", 0L));

        LocalDateTime now = LocalDateTime.now(applicationClock);
        LocalDate today = LocalDate.now(applicationClock);
        LocalDateTime oneDayAgo = now.minusHours(24);
        LocalDateTime sevenDaysAgo = now.minusDays(7);
        LocalDateTime todayStart = today.atStartOfDay();

        stats.put("dailyActiveUsers", activityLogRepository.countDistinctActiveUsersSince(oneDayAgo));
        stats.put("weeklyActiveUsers", activityLogRepository.countDistinctActiveUsersSince(sevenDaysAgo));
        stats.put("activitiesToday", activityLogRepository.countActivitiesSince(todayStart));

        Map<String, Long> actionBreakdown = new LinkedHashMap<>();
        for (Object[] row : activityLogRepository.countActionsSince(sevenDaysAgo)) {
            if (row != null && row.length >= 2 && row[0] != null && row[1] != null) {
                actionBreakdown.put(row[0].toString(), ((Number) row[1]).longValue());
            }
        }
        stats.put("actionBreakdown", actionBreakdown);

        Map<String, Long> activityTrends = new LinkedHashMap<>();
        for (int i = 6; i >= 0; i--) {
            activityTrends.put(today.minusDays(i).toString(), 0L);
        }
        for (LocalDateTime ts : activityLogRepository.findTimestampsSince(sevenDaysAgo)) {
            if (ts != null) {
                String d = ts.toLocalDate().toString();
                if (activityTrends.containsKey(d)) {
                    activityTrends.put(d, activityTrends.get(d) + 1);
                }
            }
        }
        stats.put("activityTrends", activityTrends);

        Map<String, Long> jobStatusCounts = toCountMap(jobListingRepository.countJobsGroupedByStatus());
        Map<String, Long> jobApprovalCounts = toCountMap(jobListingRepository.countJobsGroupedByApprovalStatus());
        long totalJobs = jobStatusCounts.values().stream().mapToLong(Long::longValue).sum();
        stats.put("totalJobs", totalJobs);
        stats.put("activeJobs", jobStatusCounts.getOrDefault("ACTIVE", 0L));
        stats.put("pendingJobs", jobApprovalCounts.getOrDefault("PENDING", 0L));
        stats.put("approvedJobs", jobApprovalCounts.getOrDefault("APPROVED", 0L));
        stats.put("rejectedJobs", jobApprovalCounts.getOrDefault("REJECTED", 0L));

        Map<String, Long> appStatusCounts = toCountMap(applicationRepository.countApplicationsGroupedByStatus());
        long totalApps = appStatusCounts.values().stream().mapToLong(Long::longValue).sum();
        stats.put("totalApplications", totalApps);
        stats.put("pendingApplications", appStatusCounts.getOrDefault("PENDING", 0L));
        stats.put("shortlistedApplications", appStatusCounts.getOrDefault("SHORTLISTED", 0L));
        stats.put("acceptedApplications", appStatusCounts.getOrDefault("ACCEPTED", 0L));
        stats.put("rejectedApplications", appStatusCounts.getOrDefault("REJECTED", 0L));

        return stats;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Object> getEmployerStats(Long employerId) {
        Map<String, Object> stats = new HashMap<>();

        Map<String, Long> jobStatusCounts = toCountMap(jobListingRepository.countEmployerJobsGroupedByStatus(employerId));
        Map<String, Long> jobApprovalCounts = toCountMap(jobListingRepository.countEmployerJobsGroupedByApprovalStatus(employerId));
        long totalJobs = jobStatusCounts.values().stream().mapToLong(Long::longValue).sum();
        stats.put("totalJobs", totalJobs);
        stats.put("activeJobs", jobStatusCounts.getOrDefault("ACTIVE", 0L));
        stats.put("filledJobs", jobStatusCounts.getOrDefault("FILLED", 0L));
        stats.put("pendingApprovalJobs", jobApprovalCounts.getOrDefault("PENDING", 0L));

        Map<String, Long> appStatusCounts = toCountMap(applicationRepository.countEmployerApplicationsGroupedByStatus(employerId));
        long totalApplications = appStatusCounts.values().stream().mapToLong(Long::longValue).sum();
        stats.put("totalApplications", totalApplications);
        stats.put("pendingReview", appStatusCounts.getOrDefault("PENDING", 0L));
        stats.put("shortlisted", appStatusCounts.getOrDefault("SHORTLISTED", 0L));
        stats.put("accepted", appStatusCounts.getOrDefault("ACCEPTED", 0L));
        stats.put("rejected", appStatusCounts.getOrDefault("REJECTED", 0L));

        Map<String, Long> applicantsPerJob = new LinkedHashMap<>();
        for (Object[] row : applicationRepository.countApplicantsPerJobByEmployerId(employerId)) {
            if (row != null && row.length >= 2 && row[0] != null && row[1] != null) {
                applicantsPerJob.merge(row[0].toString(), ((Number) row[1]).longValue(), Long::sum);
            }
        }
        stats.put("applicantsPerJob", applicantsPerJob);

        return stats;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Object> getJobSeekerStats(Long jobSeekerId) {
        Map<String, Object> stats = new HashMap<>();

        Map<String, Long> appStatusCounts = toCountMap(applicationRepository.countJobSeekerApplicationsGroupedByStatus(jobSeekerId));
        long totalApplied = appStatusCounts.values().stream().mapToLong(Long::longValue).sum();
        stats.put("totalApplied", totalApplied);
        stats.put("pending", appStatusCounts.getOrDefault("PENDING", 0L));
        stats.put("shortlisted", appStatusCounts.getOrDefault("SHORTLISTED", 0L));
        stats.put("accepted", appStatusCounts.getOrDefault("ACCEPTED", 0L));
        stats.put("rejected", appStatusCounts.getOrDefault("REJECTED", 0L));
        stats.put("availableJobs", jobListingRepository.countByStatusAndApprovalStatus("ACTIVE", "APPROVED"));

        return stats;
    }

    private Map<String, Long> toCountMap(List<Object[]> rows) {
        Map<String, Long> map = new HashMap<>();
        if (rows == null) {
            return map;
        }
        for (Object[] row : rows) {
            if (row != null && row.length >= 2 && row[0] != null && row[1] != null) {
                map.merge(row[0].toString().toUpperCase(Locale.ROOT), ((Number) row[1]).longValue(), Long::sum);
            }
        }
        return map;
    }
}
