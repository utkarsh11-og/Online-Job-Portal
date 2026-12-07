package com.company.jobportal.controller;

import com.company.jobportal.dto.ApplicationRequest;
import com.company.jobportal.model.ActivityLog;
import com.company.jobportal.model.Application;
import com.company.jobportal.model.JobListing;
import com.company.jobportal.model.UploadedFile;
import com.company.jobportal.model.User;
import com.company.jobportal.repository.ActivityLogRepository;
import com.company.jobportal.repository.ApplicationRepository;
import com.company.jobportal.repository.JobListingRepository;
import com.company.jobportal.repository.UploadedFileRepository;
import com.company.jobportal.repository.UserRepository;
import com.company.jobportal.service.ApplicationService;
import com.company.jobportal.service.JobListingService;
import com.company.jobportal.service.UserService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DuplicateApplicationIntegrityTest {

    @LocalServerPort
    private int port;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UploadedFileRepository uploadedFileRepository;

    @Autowired
    private JobListingRepository jobListingRepository;

    @Autowired
    private ApplicationRepository applicationRepository;

    @Autowired
    private ActivityLogRepository activityLogRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newHttpClient();

    private String registerAndLoginSeeker(String email) throws Exception {
        String regBody = objectMapper.writeValueAsString(Map.of(
                "name", "Test Seeker",
                "email", email,
                "password", "seekerPass123",
                "role", "JOB_SEEKER"
        ));
        HttpRequest regReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/auth/register"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(regBody))
                .build();
        HttpResponse<String> regResp = httpClient.send(regReq, HttpResponse.BodyHandlers.ofString());
        assertEquals(201, regResp.statusCode());

        String loginBody = objectMapper.writeValueAsString(Map.of(
                "email", email,
                "password", "seekerPass123"
        ));
        HttpRequest loginReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(loginBody))
                .build();
        HttpResponse<String> loginResp = httpClient.send(loginReq, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, loginResp.statusCode());
        User seeker = userRepository.findByEmail(email).orElseThrow();
        UploadedFile resume = new UploadedFile();
        resume.setStoredFileName("dup-test-" + UUID.randomUUID() + ".pdf");
        resume.setOriginalFileName("resume.pdf");
        resume.setContentType("application/pdf");
        resume.setFileSize(128L);
        resume.setOwner(seeker);
        UploadedFile savedResume = uploadedFileRepository.saveAndFlush(resume);
        seeker.setResumeUrl("/api/files/" + savedResume.getStoredFileName());
        userRepository.saveAndFlush(seeker);
        return objectMapper.readTree(loginResp.body()).get("token").asText();
    }

    private HttpResponse<String> submitApplicationHttp(String token, Long jobId, String coverLetter) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "jobListingId", jobId,
                "coverLetter", coverLetter
        ));
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/applications"))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private JobListing createApprovedJob() {
        User employer = userRepository.findByEmail("employer@techcorp.com").orElseThrow();
        JobListing job = new JobListing();
        job.setTitle("Integrity Test Role " + UUID.randomUUID().toString().substring(0, 8));
        job.setCompanyName("TechCorp Solutions");
        job.setDescription("Job for duplicate integrity tests");
        job.setRequirements("Java, Spring");
        job.setSalary(150000.0);
        job.setLocation("Remote");
        job.setJobType("Full-time");
        job.setEmployer(employer);
        job.setStatus("ACTIVE");
        job.setApprovalStatus("APPROVED");
        return jobListingRepository.saveAndFlush(job);
    }

    private long countSubmittedLogs(String seekerEmail, String jobTitle) {
        return activityLogRepository.findAll().stream()
                .filter(log -> seekerEmail.equals(log.getUserEmail())
                        && "APPLICATION_SUBMITTED".equals(log.getAction())
                        && log.getDetails() != null
                        && log.getDetails().contains(jobTitle))
                .count();
    }

    @Test
    void test1_and_test2_firstApplicationSucceeds_andSequentialDuplicateRejectedWithoutExtraLog() throws Exception {
        String email = "seq_" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        String token = registerAndLoginSeeker(email);
        User seeker = userRepository.findByEmail(email).orElseThrow();
        JobListing job = createApprovedJob();

        // Test 1: First application succeeds with 201 Created, 1 DB row, 1 activity log
        HttpResponse<String> firstResp = submitApplicationHttp(token, job.getId(), "First cover letter");
        assertEquals(201, firstResp.statusCode());
        assertEquals(1, applicationRepository.findByJobListingIdOrderByAppliedAtDesc(job.getId()).size());
        assertTrue(applicationRepository.existsByJobListingIdAndJobSeekerId(job.getId(), seeker.getId()));
        assertEquals(1, countSubmittedLogs(email, job.getTitle()));

        // Test 2: Sequential duplicate is rejected, count remains 1, no second activity log
        HttpResponse<String> secondResp = submitApplicationHttp(token, job.getId(), "Duplicate cover letter");
        assertTrue(secondResp.statusCode() == 400 || secondResp.statusCode() == 409,
                "Expected 400 or 409 on duplicate application, got " + secondResp.statusCode());
        JsonNode errJson = objectMapper.readTree(secondResp.body());
        assertTrue(errJson.get("error").asText().contains("already applied"));

        assertEquals(1, applicationRepository.findByJobListingIdOrderByAppliedAtDesc(job.getId()).size());
        assertEquals(1, countSubmittedLogs(email, job.getTitle()));
    }

    @Test
    void test3_databaseUniqueConstraintWorksIndependentlyOfService() {
        User seeker = userRepository.findByEmail("seeker@example.com").orElseThrow();
        JobListing job = createApprovedJob();

        Application first = new Application();
        first.setJobSeeker(seeker);
        first.setJobListing(job);
        first.setCoverLetter("Direct repo insert 1");
        applicationRepository.saveAndFlush(first);

        Application duplicate = new Application();
        duplicate.setJobSeeker(seeker);
        duplicate.setJobListing(job);
        duplicate.setCoverLetter("Direct repo insert 2");

        assertThrows(DataIntegrityViolationException.class, () -> applicationRepository.saveAndFlush(duplicate));
        assertEquals(1, applicationRepository.findByJobListingIdOrderByAppliedAtDesc(job.getId()).size());
    }

    @Test
    void test4_concurrentDuplicateAttempts_persistOnlyOneApplicationAndOneActivityLog() throws Exception {
        String email = "conc_" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        String token = registerAndLoginSeeker(email);
        JobListing job = createApprovedJob();

        int threadCount = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Future<HttpResponse<String>>> futures = new ArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            final int idx = i;
            futures.add(pool.submit(() -> {
                readyLatch.countDown();
                startLatch.await();
                return submitApplicationHttp(token, job.getId(), "Concurrent attempt " + idx);
            }));
        }

        assertTrue(readyLatch.await(5, TimeUnit.SECONDS));
        startLatch.countDown();

        int createdCount = 0;
        int duplicateRejectedCount = 0;
        for (Future<HttpResponse<String>> future : futures) {
            HttpResponse<String> resp = future.get(10, TimeUnit.SECONDS);
            if (resp.statusCode() == 201) {
                createdCount++;
            } else if (resp.statusCode() == 409 || resp.statusCode() == 400) {
                duplicateRejectedCount++;
            } else {
                fail("Unexpected status code during concurrent duplicate test: " + resp.statusCode() + " body=" + resp.body());
            }
        }
        pool.shutdown();

        assertEquals(1, createdCount, "Exactly one concurrent submission must succeed");
        assertEquals(threadCount - 1, duplicateRejectedCount, "All losing submissions must be rejected");
        assertEquals(1, applicationRepository.findByJobListingIdOrderByAppliedAtDesc(job.getId()).size());
        assertEquals(1, countSubmittedLogs(email, job.getTitle()));
    }

    @Test
    void test4b_concurrentTransactionsBypassingPreCheck_enforcedByDatabaseConstraint() throws Exception {
        User seeker = userRepository.findByEmail("seeker@example.com").orElseThrow();
        JobListing job = createApprovedJob();

        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CyclicBarrier barrier = new CyclicBarrier(2);
        List<Future<Boolean>> results = new ArrayList<>();

        for (int i = 0; i < 2; i++) {
            final int idx = i;
            results.add(pool.submit(() -> {
                try {
                    txTemplate.executeWithoutResult(status -> {
                        try {
                            barrier.await(5, TimeUnit.SECONDS);
                        } catch (Exception e) {
                            throw new RuntimeException(e);
                        }
                        Application app = new Application();
                        app.setJobSeeker(seeker);
                        app.setJobListing(job);
                        app.setCoverLetter("Concurrent DB tx " + idx);
                        applicationRepository.saveAndFlush(app);
                    });
                    return true;
                } catch (DataIntegrityViolationException ex) {
                    return false;
                }
            }));
        }

        boolean firstSucceeded = results.get(0).get(10, TimeUnit.SECONDS);
        boolean secondSucceeded = results.get(1).get(10, TimeUnit.SECONDS);
        pool.shutdown();

        assertNotEquals(firstSucceeded, secondSucceeded,
                "Exactly one concurrent transaction must commit while the other hits the DB unique constraint");
        assertEquals(1, applicationRepository.findByJobListingIdOrderByAppliedAtDesc(job.getId()).size());
    }

    @Test
    void test5_existingSeededAndDistinctPairsRemainIntact() {
        User seeker1 = userRepository.findByEmail("seeker@example.com").orElseThrow();
        User seeker2 = userRepository.findByEmail("sarah@example.com").orElseThrow();

        // Seeded DataInitializer applications remain intact and queryable
        List<Application> seeker1Apps = applicationRepository.findByJobSeekerIdOrderByAppliedAtDesc(seeker1.getId());
        List<Application> seeker2Apps = applicationRepository.findByJobSeekerIdOrderByAppliedAtDesc(seeker2.getId());
        assertFalse(seeker1Apps.isEmpty(), "Seeded application for seeker1 should remain intact");
        assertFalse(seeker2Apps.isEmpty(), "Seeded application for seeker2 should remain intact");

        // Distinct seeker/job combinations coexist cleanly under the unique constraint
        JobListing jobA = createApprovedJob();
        JobListing jobB = createApprovedJob();

        Application s1JobA = new Application();
        s1JobA.setJobSeeker(seeker1);
        s1JobA.setJobListing(jobA);
        applicationRepository.saveAndFlush(s1JobA);

        Application s1JobB = new Application();
        s1JobB.setJobSeeker(seeker1);
        s1JobB.setJobListing(jobB);
        applicationRepository.saveAndFlush(s1JobB);

        Application s2JobA = new Application();
        s2JobA.setJobSeeker(seeker2);
        s2JobA.setJobListing(jobA);
        applicationRepository.saveAndFlush(s2JobA);

        assertEquals(2, applicationRepository.findByJobListingIdOrderByAppliedAtDesc(jobA.getId()).size());
        assertEquals(1, applicationRepository.findByJobListingIdOrderByAppliedAtDesc(jobB.getId()).size());
    }

    @Test
    void test_controllerReturns409OnDuplicateConstraintViolation_And400OnUnrelatedDataIntegrityError() {
        ApplicationService mockAppService = org.mockito.Mockito.mock(ApplicationService.class);
        JobListingService mockJobService = org.mockito.Mockito.mock(JobListingService.class);
        UserService mockUserService = org.mockito.Mockito.mock(UserService.class);

        User seeker = new User();
        seeker.setId(123L);
        seeker.setEmail("race@example.com");
        seeker.setRole("JOB_SEEKER");
        org.mockito.Mockito.when(mockUserService.getUserByEmail("race@example.com"))
                .thenReturn(java.util.Optional.of(seeker));

        ApplicationController controller = new ApplicationController(mockAppService, mockJobService, mockUserService);
        ApplicationRequest req = new ApplicationRequest();
        req.setJobListingId(999L);

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("race@example.com", "n/a", List.of()));
        try {
            // 1. Unique constraint race -> 409 Conflict
            org.mockito.Mockito.doThrow(new DataIntegrityViolationException(
                            "could not execute statement [Unique index or primary key violation: uk_application_seeker_job]"))
                    .when(mockAppService).applyForJob(seeker, req);

            ResponseEntity<?> conflictResp = controller.applyForJob(req);
            assertEquals(HttpStatus.CONFLICT, conflictResp.getStatusCode());

            // 2. Unrelated DB integrity error -> 400 Bad Request (not 409)
            org.mockito.Mockito.doThrow(new DataIntegrityViolationException("Value too long for column COVER_LETTER"))
                    .when(mockAppService).applyForJob(seeker, req);
            org.mockito.Mockito.when(mockAppService.hasApplied(999L, 123L)).thenReturn(false);

            ResponseEntity<?> badReqResp = controller.applyForJob(req);
            assertEquals(HttpStatus.BAD_REQUEST, badReqResp.getStatusCode());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
