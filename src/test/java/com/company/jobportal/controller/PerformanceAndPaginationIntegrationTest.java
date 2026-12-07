package com.company.jobportal.controller;

import com.company.jobportal.config.PaginationUtils;
import com.company.jobportal.model.Application;
import com.company.jobportal.model.JobListing;
import com.company.jobportal.model.Message;
import com.company.jobportal.model.User;
import com.company.jobportal.repository.ApplicationRepository;
import com.company.jobportal.repository.JobListingRepository;
import com.company.jobportal.repository.MessageRepository;
import com.company.jobportal.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.isA;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class PerformanceAndPaginationIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JobListingRepository jobListingRepository;

    @Autowired
    private ApplicationRepository applicationRepository;

    @Autowired
    private MessageRepository messageRepository;

    @Autowired
    private BCryptPasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

    private MockMvc mockMvc;
    private User admin;
    private User employer;
    private User seeker;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        String suffix = UUID.randomUUID().toString().substring(0, 8);
        admin = saveUser("PerfAdmin", "perf.admin." + suffix + "@test.com", "ADMIN");
        employer = saveUser("PerfEmployer", "perf.emp." + suffix + "@test.com", "EMPLOYER");
        seeker = saveUser("PerfSeeker", "perf.seeker." + suffix + "@test.com", "JOB_SEEKER");

        JobListing job1 = saveJob("Opt Java Role " + suffix, "ACTIVE", "APPROVED");
        JobListing job2 = saveJob("Opt Spring Role " + suffix, "ACTIVE", "APPROVED");
        JobListing job3 = saveJob("Opt Pending Role " + suffix, "ACTIVE", "PENDING");

        Application app1 = new Application();
        app1.setJobSeeker(seeker);
        app1.setJobListing(job1);
        app1.setStatus("SHORTLISTED");
        applicationRepository.save(app1);

        Application app2 = new Application();
        app2.setJobSeeker(seeker);
        app2.setJobListing(job2);
        app2.setStatus("PENDING");
        applicationRepository.save(app2);

        Message msg = new Message();
        msg.setSender(employer);
        msg.setReceiver(seeker);
        msg.setJobListing(job1);
        msg.setContent("Opt message " + suffix);
        messageRepository.save(msg);

        Message msg2 = new Message();
        msg2.setSender(employer);
        msg2.setReceiver(seeker);
        msg2.setJobListing(job3);
        msg2.setContent("Second opt message " + suffix);
        messageRepository.save(msg2);
    }

    private User saveUser(String name, String email, String role) {
        User u = new User();
        u.setName(name);
        u.setEmail(email);
        u.setPassword(passwordEncoder.encode("Pass1234!"));
        u.setRole(role);
        return userRepository.save(u);
    }

    private JobListing saveJob(String title, String status, String approvalStatus) {
        JobListing job = new JobListing();
        job.setTitle(title);
        job.setDescription("Optimized job description");
        job.setRequirements("Java 21");
        job.setSalary(150000.0);
        job.setCompanyName(employer.getName());
        job.setLocation("Remote");
        job.setJobType("Full-time");
        job.setEmployer(employer);
        job.setStatus(status);
        job.setApprovalStatus(approvalStatus);
        return jobListingRepository.save(job);
    }

    @Test
    void paginationUtils_EnforcesBoundsAndClampsMaxSize() {
        Pageable p = PaginationUtils.toPageable(1, 500);
        assertEquals(1, p.getPageNumber());
        assertEquals(PaginationUtils.MAX_SIZE, p.getPageSize());

        assertThrows(IllegalArgumentException.class, () -> PaginationUtils.toPageable(-1, 10));
        assertThrows(IllegalArgumentException.class, () -> PaginationUtils.toPageable(0, 0));
    }

    @Test
    void endpoints_SupportPagedResponsesAndBackwardCompatibleArrays_WithLazyFetchSafety() throws Exception {
        // Unpaged preserves array format for frontend app.js compatibility
        mockMvc.perform(get("/api/jobs/public"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", isA(java.util.List.class)));

        // Paged returns PagedResponse metadata + EntityGraph-loaded employer
        mockMvc.perform(get("/api/jobs/public?page=0&size=2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").isNumber())
                .andExpect(jsonPath("$.totalPages").isNumber())
                .andExpect(jsonPath("$.first").value(true))
                .andExpect(jsonPath("$.content[0].employer.name").isNotEmpty());

        mockMvc.perform(get("/api/jobs/search?keyword=Opt&page=0&size=1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.size").value(1));

        // Invalid page/size returns 400
        mockMvc.perform(get("/api/jobs/public?page=-1&size=10"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Admin paged endpoints
        mockMvc.perform(get("/api/admin/users?page=0&size=2").with(user(admin.getEmail()).roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.totalElements").isNumber());

        mockMvc.perform(get("/api/admin/applications?page=0&size=1").with(user(admin.getEmail()).roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].jobListing.employer.name").isNotEmpty());

        mockMvc.perform(get("/api/admin/activities?page=0&size=2").with(user(admin.getEmail()).roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2));

        // Seeker, Employer, and Messages paged endpoints
        mockMvc.perform(get("/api/applications/seeker?page=0&size=1").with(user(seeker.getEmail()).roles("JOB_SEEKER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.totalElements").value(2));

        mockMvc.perform(get("/api/applications/employer?page=0&size=1").with(user(employer.getEmail()).roles("EMPLOYER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.totalElements").value(2));

        mockMvc.perform(get("/api/messages/inbox?page=0&size=1").with(user(seeker.getEmail()).roles("JOB_SEEKER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].sender.name").value("PerfEmployer"));

        // Contacts batch lookup (no N+1)
        mockMvc.perform(get("/api/messages/contacts").with(user(seeker.getEmail()).roles("JOB_SEEKER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("PerfEmployer"));
    }

    @Test
    void dashboardStatsEndpoints_ReturnAccurateDatabaseAggregates() throws Exception {
        mockMvc.perform(get("/api/jobs/employer/stats").with(user(employer.getEmail()).roles("EMPLOYER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalJobs").value(3))
                .andExpect(jsonPath("$.activeJobs").value(3))
                .andExpect(jsonPath("$.pendingApprovalJobs").value(1))
                .andExpect(jsonPath("$.totalApplications").value(2))
                .andExpect(jsonPath("$.shortlisted").value(1))
                .andExpect(jsonPath("$.pendingReview").value(1));

        mockMvc.perform(get("/api/jobs/seeker/stats").with(user(seeker.getEmail()).roles("JOB_SEEKER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalApplied").value(2))
                .andExpect(jsonPath("$.shortlisted").value(1))
                .andExpect(jsonPath("$.pending").value(1));

        mockMvc.perform(get("/api/admin/stats").with(user(admin.getEmail()).roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalUsers").isNumber())
                .andExpect(jsonPath("$.totalJobs").isNumber())
                .andExpect(jsonPath("$.totalApplications").isNumber())
                .andExpect(jsonPath("$.actionBreakdown").isMap())
                .andExpect(jsonPath("$.activityTrends").isMap());
    }

    @Test
    void deterministicPagination_HandlesIdenticalTimestampsWithoutOverlapAcrossPages() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        LocalDateTime sharedTime = LocalDateTime.of(2099, 1, 15, 10, 0, 0);

        JobListing j1 = saveJobWithTimestamp("TieJob-1-" + suffix, sharedTime);
        JobListing j2 = saveJobWithTimestamp("TieJob-2-" + suffix, sharedTime);
        JobListing j3 = saveJobWithTimestamp("TieJob-3-" + suffix, sharedTime);

        MvcResult page0Res = mockMvc.perform(get("/api/jobs/public?page=0&size=2"))
                .andExpect(status().isOk())
                .andReturn();
        MvcResult page1Res = mockMvc.perform(get("/api/jobs/public?page=1&size=2"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode page0 = objectMapper.readTree(page0Res.getResponse().getContentAsString()).get("content");
        JsonNode page1 = objectMapper.readTree(page1Res.getResponse().getContentAsString()).get("content");
        assertEquals(2, page0.size());
        assertTrue(page1.size() >= 1);

        // Top 3 jobs share future timestamp 2099-01-15T10:00:00, so they must be ordered by id DESC
        assertEquals(j3.getId().longValue(), page0.get(0).get("id").asLong());
        assertEquals(j2.getId().longValue(), page0.get(1).get("id").asLong());
        assertEquals(j1.getId().longValue(), page1.get(0).get("id").asLong());

        // Consecutive pages for /api/admin/users?page=0&size=2 and page=1&size=2 (id ASC, zero overlap)
        JsonNode usersP0 = objectMapper.readTree(mockMvc.perform(get("/api/admin/users?page=0&size=2")
                        .with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString()).get("content");
        JsonNode usersP1 = objectMapper.readTree(mockMvc.perform(get("/api/admin/users?page=1&size=2")
                        .with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString()).get("content");
        assertTrue(usersP0.get(0).get("id").asLong() < usersP0.get(1).get("id").asLong());
        assertTrue(usersP0.get(1).get("id").asLong() < usersP1.get(0).get("id").asLong());

        // Consecutive pages for /api/admin/applications (appliedAt DESC, id DESC, zero overlap)
        User s2 = saveUser("AppSeeker2", "app.s2." + suffix + "@test.com", "JOB_SEEKER");
        User s3 = saveUser("AppSeeker3", "app.s3." + suffix + "@test.com", "JOB_SEEKER");
        Application a1 = saveAppWithTimestamp(seeker, j3, sharedTime);
        Application a2 = saveAppWithTimestamp(s2, j3, sharedTime);
        Application a3 = saveAppWithTimestamp(s3, j3, sharedTime);

        JsonNode appsP0 = objectMapper.readTree(mockMvc.perform(get("/api/admin/applications?page=0&size=2")
                        .with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString()).get("content");
        JsonNode appsP1 = objectMapper.readTree(mockMvc.perform(get("/api/admin/applications?page=1&size=2")
                        .with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString()).get("content");
        assertEquals(a3.getId().longValue(), appsP0.get(0).get("id").asLong());
        assertEquals(a2.getId().longValue(), appsP0.get(1).get("id").asLong());
        assertEquals(a1.getId().longValue(), appsP1.get(0).get("id").asLong());

        Set<Long> seenAppIds = new HashSet<>();
        appsP0.forEach(n -> seenAppIds.add(n.get("id").asLong()));
        appsP1.forEach(n -> assertTrue(seenAppIds.add(n.get("id").asLong()), "Consecutive pages must not overlap"));
    }

    private JobListing saveJobWithTimestamp(String title, LocalDateTime createdAt) {
        JobListing job = new JobListing();
        job.setTitle(title);
        job.setDescription("Timestamp tie test");
        job.setRequirements("Java");
        job.setSalary(100000.0);
        job.setCompanyName(employer.getName());
        job.setEmployer(employer);
        job.setStatus("ACTIVE");
        job.setApprovalStatus("APPROVED");
        job.setCreatedAt(createdAt);
        job.setUpdatedAt(createdAt);
        return jobListingRepository.save(job);
    }

    private Application saveAppWithTimestamp(User applicant, JobListing job, LocalDateTime appliedAt) {
        Application app = new Application();
        app.setJobSeeker(applicant);
        app.setJobListing(job);
        app.setStatus("PENDING");
        app.setAppliedAt(appliedAt);
        app.setUpdatedAt(appliedAt);
        return applicationRepository.save(app);
    }

    @Test
    void seekerAvailableJobs_CountsOnlyActiveAndApprovedJobs() throws Exception {
        MvcResult beforeRes = mockMvc.perform(get("/api/jobs/seeker/stats").with(user(seeker.getEmail()).roles("JOB_SEEKER")))
                .andExpect(status().isOk())
                .andReturn();
        long beforeCount = objectMapper.readTree(beforeRes.getResponse().getContentAsString()).get("availableJobs").asLong();

        saveJob("Eligible Active Approved", "ACTIVE", "APPROVED");
        saveJob("Excluded Active Pending", "ACTIVE", "PENDING");
        saveJob("Excluded Active Rejected", "ACTIVE", "REJECTED");
        saveJob("Excluded Inactive Approved", "INACTIVE", "APPROVED");

        mockMvc.perform(get("/api/jobs/seeker/stats").with(user(seeker.getEmail()).roles("JOB_SEEKER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableJobs").value(beforeCount + 1));
    }
}
