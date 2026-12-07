package com.company.jobportal.controller;

import com.company.jobportal.dto.ApplicationRequest;
import com.company.jobportal.model.Application;
import com.company.jobportal.model.JobListing;
import com.company.jobportal.model.SystemSetting;
import com.company.jobportal.model.UploadedFile;
import com.company.jobportal.model.User;
import com.company.jobportal.repository.ActivityLogRepository;
import com.company.jobportal.repository.ApplicationRepository;
import com.company.jobportal.repository.JobListingRepository;
import com.company.jobportal.repository.SystemSettingRepository;
import com.company.jobportal.repository.UploadedFileRepository;
import com.company.jobportal.repository.UserRepository;
import com.company.jobportal.service.ApplicationService;
import com.company.jobportal.service.SystemSettingService;
import com.company.jobportal.service.UserService;
import com.company.jobportal.websocket.ActivityWebSocketHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class JobEligibilityAndStatusIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private UserService userService;

    @Autowired
    private ApplicationService applicationService;

    @Autowired
    private SystemSettingService systemSettingService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JobListingRepository jobListingRepository;

    @Autowired
    private ApplicationRepository applicationRepository;

    @Autowired
    private UploadedFileRepository uploadedFileRepository;

    @Autowired
    private SystemSettingRepository systemSettingRepository;

    @Autowired
    private ActivityLogRepository activityLogRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private Clock applicationClock;

    @MockitoSpyBean
    private ActivityWebSocketHandler activityWebSocketHandler;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final HttpClient httpClient = HttpClient.newHttpClient();

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
        doCallRealMethod().when(activityWebSocketHandler).broadcastActivity(any());
        clearInvocations(activityWebSocketHandler);
    }

    private User createUser(String role, String prefix) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User u = new User();
        u.setName(prefix + " " + suffix);
        u.setEmail(prefix.toLowerCase() + "_" + suffix + "@dm04test.com");
        u.setPassword("pass12345!");
        u.setRole(role);
        return userService.createUser(u);
    }

    private UploadedFile createResumeFor(User owner) {
        UploadedFile file = new UploadedFile();
        file.setStoredFileName("dm04-" + UUID.randomUUID() + ".pdf");
        file.setOriginalFileName("resume.pdf");
        file.setContentType("application/pdf");
        file.setFileSize(512L);
        file.setOwner(owner);
        return uploadedFileRepository.saveAndFlush(file);
    }

    private JobListing createJob(User employer, String status, String approvalStatus) {
        JobListing job = new JobListing();
        job.setTitle("Role " + UUID.randomUUID().toString().substring(0, 8));
        job.setCompanyName(employer.getName());
        job.setDescription("Build enterprise software");
        job.setRequirements("Java 21, Spring Boot");
        job.setSalary(125000.0);
        job.setLocation("Remote");
        job.setJobType("Full-time");
        job.setEmployer(employer);
        job.setStatus(status);
        job.setApprovalStatus(approvalStatus);
        return jobListingRepository.saveAndFlush(job);
    }

    private String loginJwt(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("token").asText();
    }

    private HttpResponse<String> applyHttp(String jwt, Long jobId, String resumeUrl) throws Exception {
        Map<String, Object> payload = new HashMap<>();
        payload.put("jobListingId", jobId);
        payload.put("coverLetter", "Applying");
        if (resumeUrl != null) {
            payload.put("resumeUrl", resumeUrl);
        }
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/applications"))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + jwt)
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload)))
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private long countLogs(String action, String detailsSubstring) {
        return activityLogRepository.findAll().stream()
                .filter(l -> action.equals(l.getAction()))
                .filter(l -> l.getDetails() != null && l.getDetails().contains(detailsSubstring))
                .count();
    }

    // --- Section 12.1: Application Eligibility Tests ---

    @Test
    void applicationEligibility_CoversAllJobApplicantAndResumeRules() throws Exception {
        User employer = createUser("EMPLOYER", "EligEmp");
        User seeker = createUser("JOB_SEEKER", "EligSeeker");
        User otherSeeker = createUser("JOB_SEEKER", "OtherSeeker");

        UploadedFile seekerResume = createResumeFor(seeker);
        UploadedFile foreignResume = createResumeFor(otherSeeker);
        String seekerResumeUrl = "/api/files/" + seekerResume.getStoredFileName();
        String foreignResumeUrl = "/api/files/" + foreignResume.getStoredFileName();

        JobListing activeApproved = createJob(employer, "ACTIVE", "APPROVED");
        JobListing inactiveApproved = createJob(employer, "INACTIVE", "APPROVED");
        JobListing filledApproved = createJob(employer, "FILLED", "APPROVED");
        JobListing activePending = createJob(employer, "ACTIVE", "PENDING");
        JobListing activeRejected = createJob(employer, "ACTIVE", "REJECTED");

        // 1. Nonexistent job -> 404
        mockMvc.perform(post("/api/applications")
                        .with(user(seeker.getEmail()).roles("JOB_SEEKER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "jobListingId", 999999L,
                                "resumeUrl", seekerResumeUrl))))
                .andExpect(status().isNotFound());

        // 2. INACTIVE / FILLED / PENDING / REJECTED -> 409
        for (JobListing ineligible : List.of(inactiveApproved, filledApproved, activePending, activeRejected)) {
            mockMvc.perform(post("/api/applications")
                            .with(user(seeker.getEmail()).roles("JOB_SEEKER"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "jobListingId", ineligible.getId(),
                                    "resumeUrl", seekerResumeUrl))))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").exists());
        }

        // 3. Non-JOB_SEEKER blocked at HTTP (403) and service layer (AccessDeniedException)
        mockMvc.perform(post("/api/applications")
                        .with(user(employer.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "jobListingId", activeApproved.getId(),
                                "resumeUrl", seekerResumeUrl))))
                .andExpect(status().isForbidden());

        ApplicationRequest directEmpReq = new ApplicationRequest();
        directEmpReq.setJobListingId(activeApproved.getId());
        directEmpReq.setResumeUrl(seekerResumeUrl);
        assertThrows(AccessDeniedException.class, () -> applicationService.applyForJob(employer, directEmpReq));

        // 4. Employer cannot apply to own job even if service called with misconfigured JOB_SEEKER role or owner match
        User spoofEmployerAsSeeker = createUser("JOB_SEEKER", "SpoofOwner");
        JobListing selfOwnedJob = createJob(spoofEmployerAsSeeker, "ACTIVE", "APPROVED");
        mockMvc.perform(post("/api/applications")
                        .with(user(spoofEmployerAsSeeker.getEmail()).roles("JOB_SEEKER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "jobListingId", selfOwnedJob.getId(),
                                "resumeUrl", seekerResumeUrl))))
                .andExpect(status().isForbidden());

        // 5. Missing resume -> 400
        mockMvc.perform(post("/api/applications")
                        .with(user(seeker.getEmail()).roles("JOB_SEEKER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("jobListingId", activeApproved.getId()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").exists());

        // 6. Malformed / traversal URL and nonexistent UploadedFile -> 400
        for (String badUrl : List.of("https://evil.example/resume.pdf", "../secret.pdf", "/api/files/does-not-exist.pdf")) {
            mockMvc.perform(post("/api/applications")
                            .with(user(seeker.getEmail()).roles("JOB_SEEKER"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "jobListingId", activeApproved.getId(),
                                    "resumeUrl", badUrl))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").exists());
        }

        // 7. Foreign UploadedFile owned by another user -> 403
        mockMvc.perform(post("/api/applications")
                        .with(user(seeker.getEmail()).roles("JOB_SEEKER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "jobListingId", activeApproved.getId(),
                                "resumeUrl", foreignResumeUrl))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").exists());

        // 8. Valid own uploaded resume -> 201, duplicate -> 409, profile fallback also works on another job
        mockMvc.perform(post("/api/applications")
                        .with(user(seeker.getEmail()).roles("JOB_SEEKER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "jobListingId", activeApproved.getId(),
                                "coverLetter", "Owned resume",
                                "resumeUrl", seekerResumeUrl))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.resumeUrl").value(seekerResumeUrl));

        // Duplicate application -> 409
        mockMvc.perform(post("/api/applications")
                        .with(user(seeker.getEmail()).roles("JOB_SEEKER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "jobListingId", activeApproved.getId(),
                                "resumeUrl", seekerResumeUrl))))
                .andExpect(status().isConflict());

        // Profile fallback (raw storedFileName format supported too)
        JobListing secondJob = createJob(employer, "ACTIVE", "APPROVED");
        seeker.setResumeUrl(seekerResume.getStoredFileName());
        userService.updateUser(seeker);
        mockMvc.perform(post("/api/applications")
                        .with(user(seeker.getEmail()).roles("JOB_SEEKER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("jobListingId", secondJob.getId()))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resumeUrl").value(seekerResumeUrl));
    }

    // --- Section 12.2: Daily Application Limit Tests ---

    @Test
    void dailyApplicationLimit_EnforcesConfigCalendarDayConcurrencyAndFailClosedSettings() throws Exception {
        String originalLimit = systemSettingService.getSettingValue("MAX_APPLICATIONS_PER_DAY", "20");
        User employer = createUser("EMPLOYER", "LimitEmp");
        User seekerA = createUser("JOB_SEEKER", "LimitSeekerA");
        User seekerB = createUser("JOB_SEEKER", "LimitSeekerB");
        String resumeA = "/api/files/" + createResumeFor(seekerA).getStoredFileName();
        String resumeB = "/api/files/" + createResumeFor(seekerB).getStoredFileName();

        JobListing job1 = createJob(employer, "ACTIVE", "APPROVED");
        JobListing job2 = createJob(employer, "ACTIVE", "APPROVED");
        JobListing job3 = createJob(employer, "ACTIVE", "APPROVED");
        JobListing jobYesterday = createJob(employer, "ACTIVE", "APPROVED");

        // Pre-insert an application from yesterday so calendar day separation is verified
        Application yesterdayApp = new Application();
        yesterdayApp.setJobSeeker(seekerA);
        yesterdayApp.setJobListing(jobYesterday);
        yesterdayApp.setResumeUrl(resumeA);
        yesterdayApp.setCoverLetter("Yesterday");
        yesterdayApp.setAppliedAt(LocalDateTime.now(applicationClock).minusDays(1));
        applicationRepository.saveAndFlush(yesterdayApp);

        try {
            // Admin sets MAX_APPLICATIONS_PER_DAY to 2 via /api/settings/bulk
            mockMvc.perform(post("/api/settings/bulk")
                            .with(user("admin@jobportal.com").roles("ADMIN"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("MAX_APPLICATIONS_PER_DAY", "2"))))
                    .andExpect(status().isOk());

            // Seeker A submits 2 today (yesterday's app does NOT consume today's quota)
            mockMvc.perform(post("/api/applications")
                            .with(user(seekerA.getEmail()).roles("JOB_SEEKER"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("jobListingId", job1.getId(), "resumeUrl", resumeA))))
                    .andExpect(status().isCreated());
            mockMvc.perform(post("/api/applications")
                            .with(user(seekerA.getEmail()).roles("JOB_SEEKER"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("jobListingId", job2.getId(), "resumeUrl", resumeA))))
                    .andExpect(status().isCreated());

            // 3rd application today for Seeker A -> 409 Daily limit reached
            mockMvc.perform(post("/api/applications")
                            .with(user(seekerA.getEmail()).roles("JOB_SEEKER"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("jobListingId", job3.getId(), "resumeUrl", resumeA))))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("Daily application limit")));

            // Duplicate submission to job1 even while at daily limit keeps duplicate conflict behavior
            mockMvc.perform(post("/api/applications")
                            .with(user(seekerA.getEmail()).roles("JOB_SEEKER"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("jobListingId", job1.getId(), "resumeUrl", resumeA))))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("already applied")));

            // Different applicant (Seeker B) has independent limit and can apply
            mockMvc.perform(post("/api/applications")
                            .with(user(seekerB.getEmail()).roles("JOB_SEEKER"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("jobListingId", job3.getId(), "resumeUrl", resumeB))))
                    .andExpect(status().isCreated());

            // Fail-closed checks for zero, negative, malformed, and missing setting
            for (String invalidVal : List.of("0", "-5", "abc")) {
                systemSettingService.updateSetting("MAX_APPLICATIONS_PER_DAY", invalidVal, null);
                mockMvc.perform(post("/api/applications")
                                .with(user(seekerB.getEmail()).roles("JOB_SEEKER"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(Map.of("jobListingId", job1.getId(), "resumeUrl", resumeB))))
                        .andExpect(status().isConflict());
            }

            // Missing setting row also fails closed
            SystemSetting settingRow = systemSettingRepository.findBySettingKey("MAX_APPLICATIONS_PER_DAY").orElseThrow();
            systemSettingRepository.delete(settingRow);
            systemSettingRepository.flush();
            mockMvc.perform(post("/api/applications")
                            .with(user(seekerB.getEmail()).roles("JOB_SEEKER"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("jobListingId", job1.getId(), "resumeUrl", resumeB))))
                    .andExpect(status().isConflict());

            // Recreate setting = 2 and verify concurrent requests cannot exceed limit for a fresh seeker
            systemSettingService.updateSetting("MAX_APPLICATIONS_PER_DAY", "2", "Limit per day");
            User concSeeker = createUser("JOB_SEEKER", "ConcLimitSeeker");
            String concJwt = loginJwt(concSeeker.getEmail(), "pass12345!");
            String concResume = "/api/files/" + createResumeFor(concSeeker).getStoredFileName();
            List<JobListing> concJobs = List.of(
                    createJob(employer, "ACTIVE", "APPROVED"),
                    createJob(employer, "ACTIVE", "APPROVED"),
                    createJob(employer, "ACTIVE", "APPROVED"),
                    createJob(employer, "ACTIVE", "APPROVED")
            );

            ExecutorService pool = Executors.newFixedThreadPool(4);
            CountDownLatch ready = new CountDownLatch(4);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<HttpResponse<String>>> futures = new ArrayList<>();
            for (JobListing cj : concJobs) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return applyHttp(concJwt, cj.getId(), concResume);
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            int created = 0;
            int rejected = 0;
            for (Future<HttpResponse<String>> f : futures) {
                HttpResponse<String> resp = f.get(10, TimeUnit.SECONDS);
                if (resp.statusCode() == 201) {
                    created++;
                } else if (resp.statusCode() == 409) {
                    rejected++;
                } else {
                    fail("Unexpected status code during concurrent daily limit test: " + resp.statusCode() + " body=" + resp.body());
                }
            }
            pool.shutdown();
            assertEquals(2, created, "Concurrent applications must not exceed daily limit of 2");
            assertEquals(2, rejected);
        } finally {
            systemSettingService.updateSetting("MAX_APPLICATIONS_PER_DAY", originalLimit, "Limit of job applications per job seeker per day");
        }
    }

    // --- Section 12.3 & 12.4: Job Status, Approval & Concurrency Tests ---

    @Test
    void jobStatusAndApproval_EnforcesTransitionsEditsModerationAndApplyLocking() throws Exception {
        User ownerEmp = createUser("EMPLOYER", "JobStateEmp");
        User otherEmp = createUser("EMPLOYER", "OtherStateEmp");
        User seeker = createUser("JOB_SEEKER", "LockSeeker");
        String seekerResume = "/api/files/" + createResumeFor(seeker).getStoredFileName();

        // 1. Creating job directly as FILLED rejected with 400
        mockMvc.perform(post("/api/jobs")
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Filled On Create",
                                "description", "Desc",
                                "requirements", "Req",
                                "salary", 90000,
                                "status", "FILLED"))))
                .andExpect(status().isBadRequest());

        // Create normal job & test lifecycle transitions
        JobListing job = createJob(ownerEmp, "ACTIVE", "APPROVED");
        Long jobId = job.getId();

        // Invalid status string -> 400
        mockMvc.perform(put("/api/jobs/" + jobId)
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "PAUSED"))))
                .andExpect(status().isBadRequest());

        // Non-material status transitions preserve APPROVED
        // ACTIVE -> INACTIVE
        mockMvc.perform(put("/api/jobs/" + jobId)
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "INACTIVE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INACTIVE"))
                .andExpect(jsonPath("$.approvalStatus").value("APPROVED"));

        // INACTIVE -> ACTIVE
        mockMvc.perform(put("/api/jobs/" + jobId)
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "ACTIVE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.approvalStatus").value("APPROVED"));

        // INACTIVE -> FILLED and ACTIVE -> FILLED
        mockMvc.perform(put("/api/jobs/" + jobId)
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "INACTIVE"))))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/jobs/" + jobId)
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "FILLED"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FILLED"));

        // FILLED -> INACTIVE is invalid -> 409
        mockMvc.perform(put("/api/jobs/" + jobId)
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "INACTIVE"))))
                .andExpect(status().isConflict());

        // Unauthorized employer cannot reopen FILLED -> ACTIVE (403)
        mockMvc.perform(put("/api/jobs/" + jobId)
                        .with(user(otherEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "ACTIVE"))))
                .andExpect(status().isForbidden());

        // Owner CAN reopen FILLED -> ACTIVE
        mockMvc.perform(put("/api/jobs/" + jobId)
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "ACTIVE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.approvalStatus").value("APPROVED"));

        // Material edit to APPROVED job resets approvalStatus to PENDING (and ignores caller approvalStatus)
        mockMvc.perform(put("/api/jobs/" + jobId)
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Updated Material Title",
                                "approvalStatus", "APPROVED"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approvalStatus").value("PENDING"));

        // Employer blocked from /api/admin/jobs/{id}/approval (403)
        mockMvc.perform(put("/api/admin/jobs/" + jobId + "/approval")
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("approvalStatus", "APPROVED"))))
                .andExpect(status().isForbidden());

        // Missing job during approval update returns 404 (not 500)
        mockMvc.perform(put("/api/admin/jobs/999999/approval")
                        .with(user("admin@jobportal.com").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("approvalStatus", "APPROVED"))))
                .andExpect(status().isNotFound());

        // Invalid approval string -> 400
        mockMvc.perform(put("/api/admin/jobs/" + jobId + "/approval")
                        .with(user("admin@jobportal.com").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("approvalStatus", "SUPERAPPROVED"))))
                .andExpect(status().isBadRequest());

        // PENDING -> REJECTED by ADMIN emits 1 log + broadcast after commit
        clearInvocations(activityWebSocketHandler);
        mockMvc.perform(put("/api/admin/jobs/" + jobId + "/approval")
                        .with(user("admin@jobportal.com").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("approvalStatus", "REJECTED"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approvalStatus").value("REJECTED"));
        assertEquals(1L, countLogs("JOB_APPROVAL_UPDATED", "was rejected"));
        verify(activityWebSocketHandler, times(1))
                .broadcastActivity(argThat(l -> l != null
                        && "JOB_APPROVAL_UPDATED".equals(l.getAction())
                        && l.getDetails().contains("was rejected")));

        // Admin cannot directly jump REJECTED -> APPROVED without employer resubmission (409)
        mockMvc.perform(put("/api/admin/jobs/" + jobId + "/approval")
                        .with(user("admin@jobportal.com").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("approvalStatus", "APPROVED"))))
                .andExpect(status().isConflict());

        // Employer edits REJECTED job -> resets approvalStatus to PENDING, then ADMIN approves
        mockMvc.perform(put("/api/jobs/" + jobId)
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("description", "Improved role description"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approvalStatus").value("PENDING"));

        mockMvc.perform(put("/api/admin/jobs/" + jobId + "/approval")
                        .with(user("admin@jobportal.com").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("approvalStatus", "APPROVED"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approvalStatus").value("APPROVED"));

        // Concurrency: closing a job to FILLED while applying obeys pessimistic locking cleanly
        JobListing raceJob = createJob(ownerEmp, "ACTIVE", "APPROVED");
        String seekerJwt = loginJwt(seeker.getEmail(), "pass12345!");
        String empJwt = loginJwt(ownerEmp.getEmail(), "pass12345!");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CyclicBarrier barrier = new CyclicBarrier(2);
        Future<HttpResponse<String>> applyFuture = pool.submit(() -> {
            barrier.await(5, TimeUnit.SECONDS);
            return applyHttp(seekerJwt, raceJob.getId(), seekerResume);
        });
        Future<HttpResponse<String>> closeFuture = pool.submit(() -> {
            barrier.await(5, TimeUnit.SECONDS);
            HttpRequest closeReq = HttpRequest.newBuilder()
                    .uri(URI.create("http://localhost:" + port + "/api/jobs/" + raceJob.getId()))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + empJwt)
                    .PUT(HttpRequest.BodyPublishers.ofString("{\"status\":\"FILLED\"}"))
                    .build();
            return httpClient.send(closeReq, HttpResponse.BodyHandlers.ofString());
        });

        HttpResponse<String> applyRes = applyFuture.get(10, TimeUnit.SECONDS);
        HttpResponse<String> closeRes = closeFuture.get(10, TimeUnit.SECONDS);
        pool.shutdown();

        assertEquals(200, closeRes.statusCode());
        assertTrue(applyRes.statusCode() == 201 || applyRes.statusCode() == 409,
                "Concurrent apply must either succeed before lock or see FILLED and return 409, got " + applyRes.statusCode());
        assertEquals("FILLED", jobListingRepository.findById(raceJob.getId()).orElseThrow().getStatus());
        if (applyRes.statusCode() == 409) {
            assertTrue(applicationRepository.findByJobListingIdOrderByAppliedAtDesc(raceJob.getId()).isEmpty());
        }
    }

    // --- Section 12.5: Application Status State Machine, Override & Concurrency Tests ---

    @Test
    void applicationStatusStateMachine_AdminOverrideNoOpAndConcurrency() throws Exception {
        User ownerEmp = createUser("EMPLOYER", "AppSMOwner");
        User otherEmp = createUser("EMPLOYER", "AppSMOther");
        User seeker1 = createUser("JOB_SEEKER", "AppSMSeeker1");
        User seeker2 = createUser("JOB_SEEKER", "AppSMSeeker2");
        User seeker3 = createUser("JOB_SEEKER", "AppSMSeeker3");
        User seeker4 = createUser("JOB_SEEKER", "AppSMSeeker4");

        String r1 = "/api/files/" + createResumeFor(seeker1).getStoredFileName();
        String r2 = "/api/files/" + createResumeFor(seeker2).getStoredFileName();
        String r3 = "/api/files/" + createResumeFor(seeker3).getStoredFileName();
        String r4 = "/api/files/" + createResumeFor(seeker4).getStoredFileName();

        JobListing job = createJob(ownerEmp, "ACTIVE", "APPROVED");

        Application app1 = applyDirect(seeker1, job.getId(), r1);
        Application app2 = applyDirect(seeker2, job.getId(), r2);
        Application app3 = applyDirect(seeker3, job.getId(), r3);
        Application app4 = applyDirect(seeker4, job.getId(), r4);

        // Missing application -> 404
        mockMvc.perform(put("/api/applications/999999/status")
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"REVIEWED\"}"))
                .andExpect(status().isNotFound());

        // Invalid status string -> 400
        mockMvc.perform(put("/api/applications/" + app1.getId() + "/status")
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"HIRED_MAYBE\"}"))
                .andExpect(status().isBadRequest());

        // Job seeker and non-owning employer -> 403
        mockMvc.perform(put("/api/applications/" + app1.getId() + "/status")
                        .with(user(seeker1.getEmail()).roles("JOB_SEEKER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACCEPTED\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/applications/" + app1.getId() + "/status")
                        .with(user(otherEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"REVIEWED\"}"))
                .andExpect(status().isForbidden());

        // Idempotent no-op (PENDING -> PENDING) produces zero logs or broadcasts
        clearInvocations(activityWebSocketHandler);
        long logsBeforeNoOp = countLogs("APPLICATION_STATUS_UPDATED", seeker1.getName());
        mockMvc.perform(put("/api/applications/" + app1.getId() + "/status")
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PENDING\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));
        assertEquals(logsBeforeNoOp, countLogs("APPLICATION_STATUS_UPDATED", seeker1.getName()));
        verify(activityWebSocketHandler, never())
                .broadcastActivity(argThat(l -> l != null && l.getDetails().contains(seeker1.getName())));

        // Allowed employer chain: PENDING -> REVIEWED -> SHORTLISTED -> ACCEPTED
        mockMvc.perform(put("/api/applications/" + app1.getId() + "/status")
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"REVIEWED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVIEWED"));

        // Invalid backward transition REVIEWED -> PENDING -> 409
        mockMvc.perform(put("/api/applications/" + app1.getId() + "/status")
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PENDING\"}"))
                .andExpect(status().isConflict());

        mockMvc.perform(put("/api/applications/" + app1.getId() + "/status")
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"SHORTLISTED\"}"))
                .andExpect(status().isOk());

        // Invalid backward SHORTLISTED -> REVIEWED -> 409
        mockMvc.perform(put("/api/applications/" + app1.getId() + "/status")
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"REVIEWED\"}"))
                .andExpect(status().isConflict());

        // SHORTLISTED -> ACCEPTED (terminal)
        mockMvc.perform(put("/api/applications/" + app1.getId() + "/status")
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACCEPTED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));

        // Ordinary employer CANNOT modify ACCEPTED -> 409
        mockMvc.perform(put("/api/applications/" + app1.getId() + "/status")
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"REJECTED\"}"))
                .andExpect(status().isConflict());

        // Direct transitions on app2 (PENDING -> ACCEPTED), app3 (PENDING -> REJECTED -> employer blocked 409)
        mockMvc.perform(put("/api/applications/" + app2.getId() + "/status")
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACCEPTED\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/applications/" + app3.getId() + "/status")
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"REJECTED\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/applications/" + app3.getId() + "/status")
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACCEPTED\"}"))
                .andExpect(status().isConflict());

        // Employer cannot call ADMIN override endpoint -> 403
        mockMvc.perform(put("/api/admin/applications/" + app1.getId() + "/status")
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"REJECTED\"}"))
                .andExpect(status().isForbidden());

        // ADMIN can override ACCEPTED and REJECTED and logs APPLICATION_STATUS_ADMIN_OVERRIDE after commit
        clearInvocations(activityWebSocketHandler);
        mockMvc.perform(put("/api/admin/applications/" + app1.getId() + "/status")
                        .with(user("admin@jobportal.com").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"SHORTLISTED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SHORTLISTED"));
        mockMvc.perform(put("/api/admin/applications/" + app3.getId() + "/status")
                        .with(user("admin@jobportal.com").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PENDING\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));

        // Standard endpoint /api/applications/{id}/status also permits ADMIN override on terminal ACCEPTED (app2) and logs override
        mockMvc.perform(put("/api/applications/" + app2.getId() + "/status")
                        .with(user("admin@jobportal.com").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"REJECTED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));

        assertEquals(1L, countLogs("APPLICATION_STATUS_ADMIN_OVERRIDE", seeker1.getName()));
        assertEquals(1L, countLogs("APPLICATION_STATUS_ADMIN_OVERRIDE", seeker2.getName()));
        assertEquals(1L, countLogs("APPLICATION_STATUS_ADMIN_OVERRIDE", seeker3.getName()));
        verify(activityWebSocketHandler, times(1))
                .broadcastActivity(argThat(l -> l != null
                        && "APPLICATION_STATUS_ADMIN_OVERRIDE".equals(l.getAction())
                        && l.getDetails().contains(seeker1.getName())));

        // Concurrent status updates on app4 (PENDING -> ACCEPTED vs PENDING -> REJECTED): serialized so winner commits 200 and loser sees terminal conflict 409!
        String empJwt = loginJwt(ownerEmp.getEmail(), "pass12345!");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CyclicBarrier barrier = new CyclicBarrier(2);
        Future<HttpResponse<String>> acceptFuture = pool.submit(() -> {
            barrier.await(5, TimeUnit.SECONDS);
            return updateStatusHttp(empJwt, app4.getId(), "ACCEPTED");
        });
        Future<HttpResponse<String>> rejectFuture = pool.submit(() -> {
            barrier.await(5, TimeUnit.SECONDS);
            return updateStatusHttp(empJwt, app4.getId(), "REJECTED");
        });

        int codeA = acceptFuture.get(10, TimeUnit.SECONDS).statusCode();
        int codeB = rejectFuture.get(10, TimeUnit.SECONDS).statusCode();
        pool.shutdown();

        assertTrue((codeA == 200 && codeB == 409) || (codeA == 409 && codeB == 200),
                "Exactly one terminal concurrent transition must succeed (200) and the second must hit terminal conflict (409), got " + codeA + " & " + codeB);
    }

    private Application applyDirect(User seeker, Long jobId, String resumeUrl) {
        ApplicationRequest req = new ApplicationRequest();
        req.setJobListingId(jobId);
        req.setCoverLetter("Cover letter");
        req.setResumeUrl(resumeUrl);
        return applicationService.applyForJob(seeker, req);
    }

    private HttpResponse<String> updateStatusHttp(String jwt, Long appId, String status) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/applications/" + appId + "/status"))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + jwt)
                .PUT(HttpRequest.BodyPublishers.ofString("{\"status\":\"" + status + "\"}"))
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString());
    }
}
