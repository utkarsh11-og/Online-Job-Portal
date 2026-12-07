package com.company.jobportal.controller;

import com.company.jobportal.dto.ApplicationRequest;
import com.company.jobportal.dto.MessageRequest;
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
import com.company.jobportal.service.ActivityLogService;
import com.company.jobportal.service.ApplicationService;
import com.company.jobportal.service.FileUploadService;
import com.company.jobportal.service.JobListingService;
import com.company.jobportal.service.MessageService;
import com.company.jobportal.service.UserService;
import com.company.jobportal.websocket.ActivityWebSocketHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class SafeDeletionIntegrationTest {

    @TempDir
    static Path tempUploadDir;

    @DynamicPropertySource
    static void overrideUploadDir(DynamicPropertyRegistry registry) {
        registry.add("file.upload-dir", () -> tempUploadDir.toAbsolutePath().toString());
    }

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private UserService userService;

    @Autowired
    private JobListingService jobListingService;

    @Autowired
    private ApplicationService applicationService;

    @Autowired
    private MessageService messageService;

    @Autowired
    private ActivityLogService activityLogService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JobListingRepository jobListingRepository;

    @Autowired
    private ApplicationRepository applicationRepository;

    @Autowired
    private MessageRepository messageRepository;

    @Autowired
    private UploadedFileRepository uploadedFileRepository;

    @Autowired
    private ActivityLogRepository activityLogRepository;

    @MockitoSpyBean
    private FileUploadService fileUploadService;

    @MockitoSpyBean
    private ActivityWebSocketHandler activityWebSocketHandler;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() throws Exception {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
        doCallRealMethod().when(activityWebSocketHandler).broadcastActivity(any());
        doCallRealMethod().when(fileUploadService).deletePhysicalFile(anyString());
        clearInvocations(activityWebSocketHandler, fileUploadService);
    }

    private User createUser(String role, String prefix) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User u = new User();
        u.setName(prefix + " " + suffix);
        u.setEmail(prefix.toLowerCase() + "_" + suffix + "@dm03test.com");
        u.setPassword("pass12345!");
        u.setRole(role);
        return userService.createUser(u);
    }

    private JobListing createJob(User employer, String titlePrefix) {
        JobListing job = new JobListing();
        job.setTitle(titlePrefix + " " + UUID.randomUUID().toString().substring(0, 8));
        job.setDescription("Job description");
        job.setRequirements("Java");
        job.setSalary(100000.0);
        job.setEmployer(employer);
        return jobListingService.createJobListing(job);
    }

    private UploadedFile uploadPdfFor(User owner) throws IOException {
        MockMultipartFile pdf = new MockMultipartFile(
                "file",
                "resume.pdf",
                "application/pdf",
                "%PDF-1.4\n1 0 obj\n%%EOF".getBytes(StandardCharsets.US_ASCII)
        );
        return fileUploadService.storeFile(pdf, owner);
    }

    private long countLogs(String action, String detailsSubstring) {
        return activityLogRepository.findAll().stream()
                .filter(l -> action.equals(l.getAction()))
                .filter(l -> l.getDetails() != null && l.getDetails().contains(detailsSubstring))
                .count();
    }

    private long countUserActorLogs(String email) {
        return activityLogRepository.findAll().stream()
                .filter(l -> email.equals(l.getUserEmail()))
                .count();
    }

    // --- User deletion tests ---

    @Test
    @WithMockUser(username = "admin@jobportal.com", roles = {"ADMIN"})
    void userDeletion_NonexistentUser_Returns404OnBothEndpoints() throws Exception {
        mockMvc.perform(delete("/api/admin/users/999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").exists());

        mockMvc.perform(delete("/api/users/999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").exists());

        verify(activityWebSocketHandler, never())
                .broadcastActivity(argThat(l -> l != null && "USER_DELETED".equals(l.getAction())));
    }

    @Test
    void userDeletion_AuthAndConflictProtections_EnforcedAcrossBothEndpoints() throws Exception {
        User employer = createUser("EMPLOYER", "EmpBlock");
        User seekerWithApp = createUser("JOB_SEEKER", "SeekerApp");
        User msgSender = createUser("JOB_SEEKER", "MsgSender");
        User msgReceiver = createUser("EMPLOYER", "MsgReceiver");
        JobListing empJob = createJob(employer, "Blocked Emp Job");

        // Seeker applies to employer's job (blocks BOTH seekerWithApp and employer)
        UploadedFile seekerResume = uploadPdfFor(seekerWithApp);
        ApplicationRequest appReq = new ApplicationRequest();
        appReq.setJobListingId(empJob.getId());
        appReq.setCoverLetter("Cover");
        appReq.setResumeUrl("/api/files/" + seekerResume.getStoredFileName());
        applicationService.applyForJob(seekerWithApp, appReq);

        // Message between msgSender and msgReceiver (blocks BOTH)
        MessageRequest msgReq = new MessageRequest();
        msgReq.setReceiverId(msgReceiver.getId());
        msgReq.setContent("Hello");
        messageService.sendMessage(msgSender, msgReq);

        clearInvocations(activityWebSocketHandler);

        // Unauthorized callers rejected with 403
        mockMvc.perform(delete("/api/admin/users/" + msgSender.getId())
                        .with(user(msgSender.getEmail()).roles("JOB_SEEKER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/users/" + msgSender.getId())
                        .with(user(employer.getEmail()).roles("EMPLOYER")))
                .andExpect(status().isForbidden());

        // Seeker with submitted applications -> 409
        mockMvc.perform(delete("/api/admin/users/" + seekerWithApp.getId())
                        .with(user("admin@jobportal.com").roles("ADMIN")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").exists());
        assertTrue(userRepository.findById(seekerWithApp.getId()).isPresent());

        // User with sent messages -> 409
        mockMvc.perform(delete("/api/users/" + msgSender.getId())
                        .with(user("admin@jobportal.com").roles("ADMIN")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").exists());

        // User with received messages -> 409
        mockMvc.perform(delete("/api/admin/users/" + msgReceiver.getId())
                        .with(user("admin@jobportal.com").roles("ADMIN")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").exists());

        // Employer owning job with applications -> 409
        mockMvc.perform(delete("/api/admin/users/" + employer.getId())
                        .with(user("admin@jobportal.com").roles("ADMIN")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").exists());

        assertEquals(0L, countLogs("USER_DELETED", seekerWithApp.getEmail()));
        assertEquals(0L, countLogs("USER_DELETED", msgSender.getEmail()));
        assertEquals(0L, countLogs("USER_DELETED", employer.getEmail()));
        verify(activityWebSocketHandler, never())
                .broadcastActivity(argThat(l -> l != null && "USER_DELETED".equals(l.getAction())));
    }

    @Test
    @WithMockUser(username = "admin@jobportal.com", roles = {"ADMIN"})
    void userDeletion_EmptyJobsCleanedMessagesDetachedFilesDeletedAfterCommit_PreservesHistory() throws Exception {
        User emptyJobEmployer = createUser("EMPLOYER", "EmptyJobEmp");
        JobListing emptyJob = createJob(emptyJobEmployer, "Empty Job");

        // Two unrelated users hold a conversation referencing emptyJob
        User partnerA = createUser("JOB_SEEKER", "PartnerA");
        User partnerB = createUser("JOB_SEEKER", "PartnerB");
        MessageRequest msgReq = new MessageRequest();
        msgReq.setReceiverId(partnerB.getId());
        msgReq.setJobListingId(emptyJob.getId());
        msgReq.setContent("Discussing empty job");
        Message linkedMsg = messageService.sendMessage(partnerA, msgReq);

        // Give emptyJobEmployer an unreferenced uploaded file & a historical ActivityLog
        UploadedFile meta = uploadPdfFor(emptyJobEmployer);
        Path physicalPath = tempUploadDir.resolve(meta.getStoredFileName());
        assertTrue(Files.exists(physicalPath));
        emptyJobEmployer.setResumeUrl("/api/files/" + meta.getStoredFileName());
        userService.updateUser(emptyJobEmployer);
        activityLogService.logActivity(emptyJobEmployer.getEmail(), "EMPLOYER", "CUSTOM_HISTORY", "Prior user event");

        clearInvocations(activityWebSocketHandler);

        mockMvc.perform(delete("/api/users/" + emptyJobEmployer.getId()))
                .andExpect(status().isOk());

        assertTrue(userRepository.findById(emptyJobEmployer.getId()).isEmpty());
        assertTrue(jobListingRepository.findById(emptyJob.getId()).isEmpty());

        Message reloadedMsg = messageRepository.findById(linkedMsg.getId()).orElseThrow();
        assertNull(reloadedMsg.getJobListing(), "Message referencing deleted empty job should be retained with jobListing = null");

        assertTrue(uploadedFileRepository.findById(meta.getId()).isEmpty());
        assertFalse(Files.exists(physicalPath), "Unreferenced physical file should be deleted after commit");

        // Prior user ActivityLog history (JOB_POSTED + CUSTOM_HISTORY) preserved AND new USER_DELETED persisted & broadcast
        assertEquals(2L, countUserActorLogs(emptyJobEmployer.getEmail()));
        assertEquals(1L, countLogs("CUSTOM_HISTORY", "Prior user event"));
        assertEquals(1L, countLogs("USER_DELETED", emptyJobEmployer.getEmail()));
        verify(activityWebSocketHandler, times(1))
                .broadcastActivity(argThat(l -> l != null
                        && "USER_DELETED".equals(l.getAction())
                        && l.getDetails().contains(emptyJobEmployer.getEmail())));
    }

    @Test
    @WithMockUser(username = "admin@jobportal.com", roles = {"ADMIN"})
    void userDeletion_SharedResumeFilePreservedAndBlocksConflictingDeletion() throws Exception {
        User owner = createUser("JOB_SEEKER", "FileOwner");
        User borrower = createUser("JOB_SEEKER", "FileBorrower");
        UploadedFile meta = uploadPdfFor(owner);
        Path physicalPath = tempUploadDir.resolve(meta.getStoredFileName());

        // Borrower references the same stored file in profile resumeUrl
        borrower.setResumeUrl("/api/files/" + meta.getStoredFileName());
        userService.updateUser(borrower);

        clearInvocations(activityWebSocketHandler);

        mockMvc.perform(delete("/api/admin/users/" + owner.getId()))
                .andExpect(status().isConflict());

        assertTrue(userRepository.findById(owner.getId()).isPresent());
        assertTrue(uploadedFileRepository.findById(meta.getId()).isPresent());
        assertTrue(Files.exists(physicalPath), "Shared physical file must be preserved");
        verify(activityWebSocketHandler, never())
                .broadcastActivity(argThat(l -> l != null && "USER_DELETED".equals(l.getAction())));
    }

    // --- Job deletion tests ---

    @Test
    void jobDeletion_Covers404And409AndAuthAndDetachAndAfterCommit() throws Exception {
        User ownerEmp = createUser("EMPLOYER", "JobOwner");
        User otherEmp = createUser("EMPLOYER", "OtherEmp");
        User seeker = createUser("JOB_SEEKER", "JobSeeker");

        // Nonexistent job -> 404
        mockMvc.perform(delete("/api/jobs/999999")
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").exists());

        // Job with applications -> 409
        JobListing jobWithApp = createJob(ownerEmp, "Job With App");
        UploadedFile seekerResume = uploadPdfFor(seeker);
        ApplicationRequest appReq = new ApplicationRequest();
        appReq.setJobListingId(jobWithApp.getId());
        appReq.setCoverLetter("Cover");
        appReq.setResumeUrl("/api/files/" + seekerResume.getStoredFileName());
        applicationService.applyForJob(seeker, appReq);

        clearInvocations(activityWebSocketHandler);
        mockMvc.perform(delete("/api/jobs/" + jobWithApp.getId())
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").exists());
        assertTrue(jobListingRepository.findById(jobWithApp.getId()).isPresent());
        assertEquals(0L, countLogs("JOB_DELETED", jobWithApp.getTitle()));
        verify(activityWebSocketHandler, never())
                .broadcastActivity(argThat(l -> l != null && "JOB_DELETED".equals(l.getAction())));

        // Job with messages (no apps) -> unauthorized employer gets 403; owner deletes & detaches message
        JobListing jobWithMsg = createJob(ownerEmp, "Job With Msg");
        MessageRequest msgReq = new MessageRequest();
        msgReq.setReceiverId(ownerEmp.getId());
        msgReq.setJobListingId(jobWithMsg.getId());
        msgReq.setContent("Question about job");
        Message savedMsg = messageService.sendMessage(seeker, msgReq);

        mockMvc.perform(delete("/api/jobs/" + jobWithMsg.getId())
                        .with(user(otherEmp.getEmail()).roles("EMPLOYER")))
                .andExpect(status().isForbidden());

        clearInvocations(activityWebSocketHandler);
        mockMvc.perform(delete("/api/jobs/" + jobWithMsg.getId())
                        .with(user(ownerEmp.getEmail()).roles("EMPLOYER")))
                .andExpect(status().isOk());
        assertTrue(jobListingRepository.findById(jobWithMsg.getId()).isEmpty());
        Message detached = messageRepository.findById(savedMsg.getId()).orElseThrow();
        assertNull(detached.getJobListing());
        assertEquals(1L, countLogs("JOB_DELETED", jobWithMsg.getTitle()));
        verify(activityWebSocketHandler, times(1))
                .broadcastActivity(argThat(l -> l != null
                        && "JOB_DELETED".equals(l.getAction())
                        && l.getDetails().contains(jobWithMsg.getTitle())));

        // ADMIN override can delete another employer's empty job, and broadcast happens only AFTER_COMMIT
        JobListing adminTargetJob = createJob(ownerEmp, "Admin Target Empty Job");
        clearInvocations(activityWebSocketHandler);
        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        User adminUser = userRepository.findByEmail("admin@jobportal.com").orElseThrow();

        txTemplate.executeWithoutResult(status -> {
            jobListingService.deleteJobListing(adminTargetJob.getId(), adminUser);
            verify(activityWebSocketHandler, never())
                    .broadcastActivity(argThat(l -> l != null
                            && "JOB_DELETED".equals(l.getAction())
                            && l.getDetails().contains(adminTargetJob.getTitle())));
        });

        assertTrue(jobListingRepository.findById(adminTargetJob.getId()).isEmpty());
        verify(activityWebSocketHandler, times(1))
                .broadcastActivity(argThat(l -> l != null
                        && "JOB_DELETED".equals(l.getAction())
                        && l.getDetails().contains(adminTargetJob.getTitle())));
    }

    // --- Application deletion tests ---

    @Test
    void applicationDeletion_Covers404AndOwnershipAndAdminAndPreservesFilesAndLogs() throws Exception {
        User employer = createUser("EMPLOYER", "AppEmp");
        User seeker1 = createUser("JOB_SEEKER", "AppSeeker1");
        User seeker2 = createUser("JOB_SEEKER", "AppSeeker2");
        JobListing job1 = createJob(employer, "App Job 1");
        JobListing job2 = createJob(employer, "App Job 2");

        UploadedFile uploaded = uploadPdfFor(seeker1);
        Path physicalPath = tempUploadDir.resolve(uploaded.getStoredFileName());
        String fileUrl = "/api/files/" + uploaded.getStoredFileName();
        seeker1.setResumeUrl(fileUrl);
        userService.updateUser(seeker1);

        ApplicationRequest req1 = new ApplicationRequest();
        req1.setJobListingId(job1.getId());
        req1.setResumeUrl(fileUrl);
        Application app1 = applicationService.applyForJob(seeker1, req1);

        ApplicationRequest req2 = new ApplicationRequest();
        req2.setJobListingId(job2.getId());
        req2.setResumeUrl(fileUrl);
        Application app2 = applicationService.applyForJob(seeker1, req2);

        // Missing application -> 404
        mockMvc.perform(delete("/api/applications/999999")
                        .with(user(seeker1.getEmail()).roles("JOB_SEEKER")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").exists());

        // Unauthorized users -> 403 and no APPLICATION_DELETED broadcast
        clearInvocations(activityWebSocketHandler);
        mockMvc.perform(delete("/api/applications/" + app1.getId())
                        .with(user(seeker2.getEmail()).roles("JOB_SEEKER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/applications/" + app1.getId())
                        .with(user(employer.getEmail()).roles("EMPLOYER")))
                .andExpect(status().isForbidden());
        verify(activityWebSocketHandler, never())
                .broadcastActivity(argThat(l -> l != null && "APPLICATION_DELETED".equals(l.getAction())));

        // Owner deletes app1 -> succeeds, preserves UploadedFile + physical file, logs once
        clearInvocations(activityWebSocketHandler);
        mockMvc.perform(delete("/api/applications/" + app1.getId())
                        .with(user(seeker1.getEmail()).roles("JOB_SEEKER")))
                .andExpect(status().isOk());
        assertTrue(applicationRepository.findById(app1.getId()).isEmpty());
        assertTrue(uploadedFileRepository.findById(uploaded.getId()).isPresent());
        assertTrue(Files.exists(physicalPath), "Deleting application must preserve UploadedFile and physical file");
        assertEquals(1L, countLogs("APPLICATION_DELETED", job1.getTitle()));
        verify(activityWebSocketHandler, times(1))
                .broadcastActivity(argThat(l -> l != null
                        && "APPLICATION_DELETED".equals(l.getAction())
                        && l.getDetails().contains(job1.getTitle())));

        // ADMIN deletes app2 -> succeeds, preserves physical file, logs once
        clearInvocations(activityWebSocketHandler);
        mockMvc.perform(delete("/api/applications/" + app2.getId())
                        .with(user("admin@jobportal.com").roles("ADMIN")))
                .andExpect(status().isOk());
        assertTrue(applicationRepository.findById(app2.getId()).isEmpty());
        assertTrue(Files.exists(physicalPath));
        assertEquals(1L, countLogs("APPLICATION_DELETED", job2.getTitle()));
        verify(activityWebSocketHandler, times(1))
                .broadcastActivity(argThat(l -> l != null
                        && "APPLICATION_DELETED".equals(l.getAction())
                        && l.getDetails().contains(job2.getTitle())));
    }

    // --- File cleanup lifecycle integration tests ---

    @Test
    void fileCleanup_AfterCommitDeletesOnlyOnCommitNotRollbackAndIsolatesIoFailure() throws Exception {
        User user1 = createUser("JOB_SEEKER", "Cleanup1");
        UploadedFile meta1 = uploadPdfFor(user1);
        Path path1 = tempUploadDir.resolve(meta1.getStoredFileName());
        assertTrue(Files.exists(path1));

        // 1. Rollback must NOT delete physical file
        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        assertThrows(IllegalStateException.class, () ->
                txTemplate.executeWithoutResult(status -> {
                    boolean deleted = fileUploadService.deleteMetadataIfUnreferenced(meta1, user1.getId());
                    assertTrue(deleted);
                    // Must NOT delete before commit
                    assertTrue(Files.exists(path1), "Physical file must remain until transaction commits");
                    throw new IllegalStateException("Forced rollback");
                }));

        assertTrue(uploadedFileRepository.findById(meta1.getId()).isPresent());
        assertTrue(Files.exists(path1), "Rollback must preserve physical file");

        // 2. Commit deletes file only AFTER commit (not before)
        txTemplate.executeWithoutResult(status -> {
            UploadedFile fresh = uploadedFileRepository.findById(meta1.getId()).orElseThrow();
            assertTrue(fileUploadService.deleteMetadataIfUnreferenced(fresh, user1.getId()));
            assertTrue(Files.exists(path1), "Physical file must not be deleted before commit");
        });
        assertTrue(uploadedFileRepository.findById(meta1.getId()).isEmpty());
        assertFalse(Files.exists(path1), "Physical file should be deleted after commit");

        // 3. Similar filename (substring collision check) & raw filename reference protection
        User user2 = createUser("JOB_SEEKER", "Cleanup2");
        UploadedFile meta2 = uploadPdfFor(user2);
        Path path2 = tempUploadDir.resolve(meta2.getStoredFileName());

        User unrelated = createUser("JOB_SEEKER", "SubstrUser");
        // Similar filename should NOT block meta2, whereas exact raw filename SHOULD block meta2
        unrelated.setResumeUrl("/api/files/prefix_" + meta2.getStoredFileName());
        userService.updateUser(unrelated);
        assertFalse(fileUploadService.hasRemainingReferences(meta2.getStoredFileName(), user2.getId()));

        unrelated.setResumeUrl(meta2.getStoredFileName()); // raw filename format
        userService.updateUser(unrelated);
        assertTrue(fileUploadService.hasRemainingReferences(meta2.getStoredFileName(), user2.getId()));
        assertFalse(fileUploadService.deleteMetadataIfUnreferenced(meta2, user2.getId()));
        assertTrue(Files.exists(path2));

        // 4. I/O failure during AFTER_COMMIT cleanup does NOT roll back committed DB deletion
        User user3 = createUser("JOB_SEEKER", "IoFailUser");
        UploadedFile meta3 = uploadPdfFor(user3);
        Path path3 = tempUploadDir.resolve(meta3.getStoredFileName());
        try {
            doThrow(new IOException("Simulated disk error")).when(fileUploadService).deletePhysicalFile(meta3.getStoredFileName());

            mockMvc.perform(delete("/api/admin/users/" + user3.getId())
                            .with(user("admin@jobportal.com").roles("ADMIN")))
                    .andExpect(status().isOk());

            assertTrue(userRepository.findById(user3.getId()).isEmpty(), "Committed user delete must survive cleanup I/O error");
            assertTrue(uploadedFileRepository.findById(meta3.getId()).isEmpty(), "Committed metadata delete must survive cleanup I/O error");
            assertTrue(Files.exists(path3));
        } finally {
            doCallRealMethod().when(fileUploadService).deletePhysicalFile(anyString());
            Files.deleteIfExists(path3);
            Files.deleteIfExists(path2);
        }
    }

    @Test
    void storeFile_TransactionRollbackAfterSaveCleansUpWrittenPhysicalFile() {
        User seeker = createUser("JOB_SEEKER", "TxUploadUser");
        MockMultipartFile pdf = new MockMultipartFile(
                "file",
                "rollback.pdf",
                "application/pdf",
                "%PDF-1.4\n1 0 obj\n%%EOF".getBytes(StandardCharsets.US_ASCII)
        );

        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        final String[] storedNameHolder = new String[1];
        assertThrows(IllegalStateException.class, () ->
                txTemplate.executeWithoutResult(status -> {
                    try {
                        UploadedFile saved = fileUploadService.storeFile(pdf, seeker);
                        storedNameHolder[0] = saved.getStoredFileName();
                        assertTrue(Files.exists(tempUploadDir.resolve(saved.getStoredFileName())));
                    } catch (IOException e) {
                        fail(e);
                    }
                    throw new IllegalStateException("Outer transaction rolled back after storeFile");
                }));

        assertNotNull(storedNameHolder[0]);
        assertTrue(uploadedFileRepository.findByStoredFileName(storedNameHolder[0]).isEmpty());
        assertFalse(Files.exists(tempUploadDir.resolve(storedNameHolder[0])),
                "Physical file written inside rolled-back transaction should be compensated");
    }
}
