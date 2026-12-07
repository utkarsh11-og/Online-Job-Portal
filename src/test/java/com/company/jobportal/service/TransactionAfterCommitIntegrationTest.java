package com.company.jobportal.service;

import com.company.jobportal.dto.ApplicationRequest;
import com.company.jobportal.dto.ChangePasswordRequest;
import com.company.jobportal.dto.MessageRequest;
import com.company.jobportal.dto.ProfileUpdateRequest;
import com.company.jobportal.event.ActivityLoggedEvent;
import com.company.jobportal.exception.ConflictException;
import com.company.jobportal.model.ActivityLog;
import com.company.jobportal.model.Application;
import com.company.jobportal.model.JobListing;
import com.company.jobportal.model.Message;
import com.company.jobportal.model.UploadedFile;
import com.company.jobportal.model.User;
import com.company.jobportal.repository.ActivityLogRepository;
import com.company.jobportal.repository.ApplicationRepository;
import com.company.jobportal.repository.JobListingRepository;
import com.company.jobportal.repository.MessageRepository;
import com.company.jobportal.repository.UploadedFileRepository;
import com.company.jobportal.repository.UserRepository;
import com.company.jobportal.websocket.ActivityWebSocketHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class TransactionAfterCommitIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ApplicationEventPublisher applicationEventPublisher;

    @Autowired
    private ActivityLogService activityLogService;

    @Autowired
    private JobListingService jobListingService;

    @Autowired
    private ApplicationService applicationService;

    @Autowired
    private MessageService messageService;

    @Autowired
    private SystemSettingService systemSettingService;

    @Autowired
    private UserService userService;

    @Autowired
    private UserAccountService userAccountService;

    @Autowired
    private ActivityLogRepository activityLogRepository;

    @Autowired
    private JobListingRepository jobListingRepository;

    @Autowired
    private ApplicationRepository applicationRepository;

    @Autowired
    private MessageRepository messageRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UploadedFileRepository uploadedFileRepository;

    @MockitoSpyBean
    private ActivityWebSocketHandler activityWebSocketHandler;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
        doCallRealMethod().when(activityWebSocketHandler).broadcastActivity(any());
        clearInvocations(activityWebSocketHandler);
    }

    private User createUniqueUser(String role, String prefix) {
        User u = new User();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        u.setName(prefix + " " + suffix);
        u.setEmail(prefix.toLowerCase() + "_" + suffix + "@dm02test.com");
        u.setPassword("secretPass123!");
        u.setRole(role);
        return userService.createUser(u);
    }

    private long countActivities(String action, String detailsSubstring) {
        return activityLogRepository.findAll().stream()
                .filter(log -> action.equals(log.getAction()))
                .filter(log -> log.getDetails() != null && log.getDetails().contains(detailsSubstring))
                .count();
    }

    private long countActivitiesForUser(String userEmail, String action, String detailsSubstring) {
        return activityLogRepository.findAll().stream()
                .filter(log -> userEmail.equals(log.getUserEmail()))
                .filter(log -> action.equals(log.getAction()))
                .filter(log -> log.getDetails() != null && log.getDetails().contains(detailsSubstring))
                .count();
    }

    @Test
    void A_eventCommitTest_BroadcastsOnlyAfterTransactionCommits() {
        String marker = "DM02_COMMIT_" + UUID.randomUUID();
        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        txTemplate.executeWithoutResult(status -> {
            activityLogService.logActivity("admin@jobportal.com", "ADMIN", "DM02_TEST", marker);
            // Must NOT broadcast while transaction is still open before commit
            verify(activityWebSocketHandler, never())
                    .broadcastActivity(argThat(l -> l != null && marker.equals(l.getDetails())));
        });

        assertEquals(1L, countActivities("DM02_TEST", marker));
        verify(activityWebSocketHandler, times(1))
                .broadcastActivity(argThat(l -> l != null && marker.equals(l.getDetails())));
    }

    @Test
    void B_eventRollbackTest_NoActivityLogCommittedAndNoBroadcastEmitted() {
        String marker = "DM02_ROLLBACK_" + UUID.randomUUID();
        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        assertThrows(IllegalStateException.class, () ->
                txTemplate.executeWithoutResult(status -> {
                    activityLogService.logActivity("admin@jobportal.com", "ADMIN", "DM02_ROLLBACK", marker);
                    throw new IllegalStateException("Forced rollback after logActivity");
                })
        );

        assertEquals(0L, countActivities("DM02_ROLLBACK", marker));
        verify(activityWebSocketHandler, never())
                .broadcastActivity(argThat(l -> l != null && marker.equals(l.getDetails())));
    }

    @Test
    void C_broadcastFailureIsolationTest_DoesNotRollBackCommittedWorkflow() {
        User employer = createUniqueUser("EMPLOYER", "IsoEmployer");
        String jobTitle = "Isolation Engineer " + UUID.randomUUID();

        try {
            doThrow(new RuntimeException("Simulated WebSocket runtime failure"))
                    .when(activityWebSocketHandler).broadcastActivity(any(ActivityLog.class));

            JobListing job = new JobListing();
            job.setTitle(jobTitle);
            job.setDescription("Build resilient systems");
            job.setRequirements("Java 21");
            job.setSalary(130000.0);
            job.setLocation("Remote");
            job.setJobType("Full-time");
            job.setEmployer(employer);

            JobListing created = assertDoesNotThrow(() -> jobListingService.createJobListing(job));
            assertNotNull(created.getId());
            assertTrue(jobListingRepository.findById(created.getId()).isPresent());
            assertEquals(1L, countActivities("JOB_POSTED", jobTitle));
            verify(activityWebSocketHandler, atLeastOnce())
                    .broadcastActivity(argThat(l -> l != null
                            && "JOB_POSTED".equals(l.getAction())
                            && l.getDetails().contains(jobTitle)));
        } finally {
            doCallRealMethod().when(activityWebSocketHandler).broadcastActivity(any());
        }
    }

    @Test
    void D_noTransactionBehaviorTest_DirectEventOutsideTransactionDoesNotBroadcast() {
        String marker = "DM02_NO_TX_" + UUID.randomUUID();
        ActivityLog unsavedLog = new ActivityLog("admin@jobportal.com", "ADMIN", "DM02_NO_TX", marker);

        applicationEventPublisher.publishEvent(new ActivityLoggedEvent(unsavedLog));

        verify(activityWebSocketHandler, never())
                .broadcastActivity(argThat(l -> l != null && marker.equals(l.getDetails())));
    }

    @Test
    void E_systemSettingsAtomicityTest_FailureOnSecondKeyRollsBackFirstKeyAndActivity() {
        String originalSiteName = systemSettingService.getSettingValue("SITE_NAME", "JobSphere Global Portal");
        long beforeLogCount = countActivities("SETTINGS_UPDATED", "Bulk updated");

        Map<String, String> failingUpdates = new LinkedHashMap<>();
        failingUpdates.put("SITE_NAME", "Partially Mutated Portal Name");
        failingUpdates.put("ALLOW_REGISTRATION", null); // Violates nullable = false constraint

        assertThrows(DataIntegrityViolationException.class, () -> systemSettingService.updateSettings(failingUpdates));

        assertEquals(originalSiteName, systemSettingService.getSettingValue("SITE_NAME", null));
        assertEquals(beforeLogCount, countActivities("SETTINGS_UPDATED", "Bulk updated"));
        verify(activityWebSocketHandler, never())
                .broadcastActivity(argThat(l -> l != null && "SETTINGS_UPDATED".equals(l.getAction())));
    }

    @Test
    void F_userDeletionFailureTest_FkViolationPreventsUserDeletedLogAndBroadcast() {
        User employer = createUniqueUser("EMPLOYER", "FkEmployer");
        User seeker = createUniqueUser("JOB_SEEKER", "FkApplicant");
        JobListing job = new JobListing();
        job.setTitle("FK Owned Job " + UUID.randomUUID());
        job.setDescription("Owned job preventing user deletion");
        job.setRequirements("SQL");
        job.setSalary(95000.0);
        job.setEmployer(employer);
        JobListing savedJob = jobListingService.createJobListing(job);

        UploadedFile seekerResume = new UploadedFile();
        seekerResume.setStoredFileName("dm02-fk-" + UUID.randomUUID() + ".pdf");
        seekerResume.setOriginalFileName("resume.pdf");
        seekerResume.setContentType("application/pdf");
        seekerResume.setFileSize(64L);
        seekerResume.setOwner(seeker);
        seekerResume = uploadedFileRepository.saveAndFlush(seekerResume);

        ApplicationRequest appReq = new ApplicationRequest();
        appReq.setJobListingId(savedJob.getId());
        appReq.setCoverLetter("Applying to block employer deletion");
        appReq.setResumeUrl("/api/files/" + seekerResume.getStoredFileName());
        applicationService.applyForJob(seeker, appReq);

        clearInvocations(activityWebSocketHandler);

        assertThrows(ConflictException.class,
                () -> userAccountService.deleteUserByAdmin(employer.getId(), "admin@jobportal.com"));

        assertTrue(userRepository.findById(employer.getId()).isPresent());
        assertEquals(0L, countActivities("USER_DELETED", employer.getEmail()));
        verify(activityWebSocketHandler, never())
                .broadcastActivity(argThat(l -> l != null && "USER_DELETED".equals(l.getAction())));

        // Verify deletion on an unreferenced user succeeds and emits USER_DELETED after commit
        User deletableUser = createUniqueUser("JOB_SEEKER", "DeletableSeeker");
        clearInvocations(activityWebSocketHandler);
        userAccountService.deleteUserByAdmin(deletableUser.getId(), "admin@jobportal.com");

        assertTrue(userRepository.findById(deletableUser.getId()).isEmpty());
        assertEquals(1L, countActivities("USER_DELETED", deletableUser.getEmail()));
        verify(activityWebSocketHandler, times(1))
                .broadcastActivity(argThat(l -> l != null
                        && "USER_DELETED".equals(l.getAction())
                        && l.getDetails().contains(deletableUser.getEmail())));
    }

    @Test
    void G_businessWorkflowRegressions_ServicesAndControllersCommitAndBroadcastAfterCommit() throws Exception {
        // 1. Job creation + approval
        User employer = createUniqueUser("EMPLOYER", "RegEmployer");
        String jobTitle = "Regression Job " + UUID.randomUUID();
        JobListing job = new JobListing();
        job.setTitle(jobTitle);
        job.setDescription("Job description");
        job.setRequirements("Spring Boot");
        job.setSalary(115000.0);
        job.setEmployer(employer);

        clearInvocations(activityWebSocketHandler);
        JobListing createdJob = jobListingService.createJobListing(job);
        assertEquals(1L, countActivities("JOB_POSTED", jobTitle));
        verify(activityWebSocketHandler, times(1))
                .broadcastActivity(argThat(l -> l != null
                        && "JOB_POSTED".equals(l.getAction())
                        && l.getDetails().contains(jobTitle)));

        createdJob.setApprovalStatus("PENDING");
        createdJob = jobListingRepository.saveAndFlush(createdJob);
        clearInvocations(activityWebSocketHandler);
        JobListing approvedJob = jobListingService.updateApprovalStatus(createdJob.getId(), "APPROVED");
        assertEquals("APPROVED", approvedJob.getApprovalStatus());
        assertEquals(1L, countActivities("JOB_APPROVAL_UPDATED", jobTitle));
        verify(activityWebSocketHandler, times(1))
                .broadcastActivity(argThat(l -> l != null
                        && "JOB_APPROVAL_UPDATED".equals(l.getAction())
                        && l.getDetails().contains(jobTitle)));

        // 2. Application apply + status update
        User seeker = createUniqueUser("JOB_SEEKER", "RegSeeker");
        UploadedFile regResume = new UploadedFile();
        regResume.setStoredFileName("dm02-reg-" + UUID.randomUUID() + ".pdf");
        regResume.setOriginalFileName("resume.pdf");
        regResume.setContentType("application/pdf");
        regResume.setFileSize(64L);
        regResume.setOwner(seeker);
        regResume = uploadedFileRepository.saveAndFlush(regResume);

        ApplicationRequest appReq = new ApplicationRequest();
        appReq.setJobListingId(createdJob.getId());
        appReq.setCoverLetter("Excited to apply");
        appReq.setResumeUrl("/api/files/" + regResume.getStoredFileName());
        Application application = applicationService.applyForJob(seeker, appReq);

        clearInvocations(activityWebSocketHandler);
        Application updatedApp = applicationService.updateApplicationStatus(application.getId(), "SHORTLISTED", employer);
        assertEquals("SHORTLISTED", updatedApp.getStatus());
        assertEquals(1L, countActivities("APPLICATION_STATUS_UPDATED", seeker.getName()));
        verify(activityWebSocketHandler, times(1))
                .broadcastActivity(argThat(l -> l != null
                        && "APPLICATION_STATUS_UPDATED".equals(l.getAction())
                        && l.getDetails().contains(seeker.getName())));

        // 3. Message sending
        clearInvocations(activityWebSocketHandler);
        MessageRequest msgReq = new MessageRequest();
        msgReq.setReceiverId(seeker.getId());
        msgReq.setJobListingId(createdJob.getId());
        msgReq.setContent("Hello candidate " + UUID.randomUUID());
        Message savedMessage = messageService.sendMessage(employer, msgReq);
        assertNotNull(savedMessage.getId());
        assertTrue(messageRepository.findById(savedMessage.getId()).isPresent());
        assertEquals(1L, countActivities("MESSAGE_SENT", seeker.getName()));
        verify(activityWebSocketHandler, times(1))
                .broadcastActivity(argThat(l -> l != null
                        && "MESSAGE_SENT".equals(l.getAction())
                        && l.getDetails().contains(seeker.getName())));

        // 4. User registration via HTTP
        clearInvocations(activityWebSocketHandler);
        String regEmail = "reg_" + UUID.randomUUID().toString().substring(0, 8) + "@dm02test.com";
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Registered Seeker",
                                "email", regEmail,
                                "password", "pass12345",
                                "role", "JOB_SEEKER"
                        ))))
                .andExpect(status().isCreated());
        assertTrue(userRepository.findByEmail(regEmail).isPresent());
        assertEquals(1L, countActivities("USER_REGISTERED", "Registered Seeker"));
        verify(activityWebSocketHandler, times(1))
                .broadcastActivity(argThat(l -> l != null
                        && "USER_REGISTERED".equals(l.getAction())
                        && regEmail.equals(l.getUserEmail())));

        // 5. Profile update via HTTP
        clearInvocations(activityWebSocketHandler);
        ProfileUpdateRequest profileReq = new ProfileUpdateRequest();
        profileReq.setHeadline("Senior Java Architect");
        profileReq.setSkills("Java, Spring, Transactions");
        mockMvc.perform(put("/api/users/profile")
                        .with(user(regEmail).roles("JOB_SEEKER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(profileReq)))
                .andExpect(status().isOk());
        assertEquals("Senior Java Architect", userRepository.findByEmail(regEmail).orElseThrow().getHeadline());
        assertEquals(1L, countActivitiesForUser(regEmail, "PROFILE_UPDATED", "Updated profile details"));
        verify(activityWebSocketHandler, times(1))
                .broadcastActivity(argThat(l -> l != null
                        && "PROFILE_UPDATED".equals(l.getAction())
                        && regEmail.equals(l.getUserEmail())));

        // 6. Password change via HTTP (success & failure isolation)
        clearInvocations(activityWebSocketHandler);
        ChangePasswordRequest pwdReq = new ChangePasswordRequest();
        pwdReq.setCurrentPassword("pass12345");
        pwdReq.setNewPassword("newPass12345!");
        mockMvc.perform(put("/api/users/password")
                        .with(user(regEmail).roles("JOB_SEEKER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(pwdReq)))
                .andExpect(status().isOk());
        assertEquals(1L, countActivitiesForUser(regEmail, "PASSWORD_CHANGED", "Updated account password"));
        verify(activityWebSocketHandler, times(1))
                .broadcastActivity(argThat(l -> l != null
                        && "PASSWORD_CHANGED".equals(l.getAction())
                        && regEmail.equals(l.getUserEmail())));

        // Wrong current password must NOT log or broadcast
        clearInvocations(activityWebSocketHandler);
        ChangePasswordRequest badPwdReq = new ChangePasswordRequest();
        badPwdReq.setCurrentPassword("wrongPass");
        badPwdReq.setNewPassword("anotherPass123!");
        mockMvc.perform(put("/api/users/password")
                        .with(user(regEmail).roles("JOB_SEEKER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(badPwdReq)))
                .andExpect(status().isBadRequest());
        assertEquals(1L, countActivitiesForUser(regEmail, "PASSWORD_CHANGED", "Updated account password"));
        verify(activityWebSocketHandler, never())
                .broadcastActivity(argThat(l -> l != null
                        && "PASSWORD_CHANGED".equals(l.getAction())
                        && regEmail.equals(l.getUserEmail())));
    }

    @Test
    @WithMockUser(username = "admin@jobportal.com", roles = {"ADMIN"})
    void G2_rolledBackJobCreation_LeavesNoJobOrActivityLogOrBroadcast() {
        User employer = createUniqueUser("EMPLOYER", "RollbackJobEmployer");
        String badJobTitle = "Invalid Null Salary Job " + UUID.randomUUID();
        JobListing invalidJob = new JobListing();
        invalidJob.setTitle(badJobTitle);
        invalidJob.setDescription("Desc");
        invalidJob.setRequirements("Req");
        invalidJob.setSalary(null); // Violates nullable = false on JobListing.salary
        invalidJob.setEmployer(employer);

        clearInvocations(activityWebSocketHandler);
        assertThrows(DataIntegrityViolationException.class, () -> jobListingService.createJobListing(invalidJob));

        List<JobListing> employerJobs = jobListingRepository.findByEmployerIdOrderByCreatedAtDesc(employer.getId());
        assertTrue(employerJobs.isEmpty());
        assertEquals(0L, countActivities("JOB_POSTED", badJobTitle));
        verify(activityWebSocketHandler, never())
                .broadcastActivity(argThat(l -> l != null
                        && "JOB_POSTED".equals(l.getAction())
                        && l.getDetails().contains(badJobTitle)));
    }
}
