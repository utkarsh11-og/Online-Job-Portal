package com.company.jobportal.service;

import com.company.jobportal.dto.ApplicationRequest;
import com.company.jobportal.exception.ConflictException;
import com.company.jobportal.exception.ResourceNotFoundException;
import com.company.jobportal.model.Application;
import com.company.jobportal.model.JobListing;
import com.company.jobportal.model.UploadedFile;
import com.company.jobportal.model.User;
import com.company.jobportal.repository.ApplicationRepository;
import com.company.jobportal.repository.JobListingRepository;
import com.company.jobportal.repository.UploadedFileRepository;
import com.company.jobportal.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ApplicationServiceTest {

    @Mock
    private ApplicationRepository applicationRepository;

    @Mock
    private JobListingRepository jobListingRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private UploadedFileRepository uploadedFileRepository;

    @Mock
    private SystemSettingService systemSettingService;

    @Mock
    private ActivityLogService activityLogService;

    @Spy
    private Clock applicationClock = Clock.systemDefaultZone();

    @InjectMocks
    private ApplicationServiceImpl applicationService;

    private User jobSeeker;
    private User employer;
    private JobListing jobListing;
    private UploadedFile seekerResumeFile;

    @BeforeEach
    void setUp() {
        jobSeeker = new User();
        jobSeeker.setId(20L);
        jobSeeker.setName("John Seeker");
        jobSeeker.setEmail("john@seeker.com");
        jobSeeker.setRole("JOB_SEEKER");
        jobSeeker.setResumeUrl("/api/files/resume.pdf");

        seekerResumeFile = new UploadedFile();
        seekerResumeFile.setId(5L);
        seekerResumeFile.setStoredFileName("resume.pdf");
        seekerResumeFile.setOriginalFileName("resume.pdf");
        seekerResumeFile.setContentType("application/pdf");
        seekerResumeFile.setFileSize(100L);
        seekerResumeFile.setOwner(jobSeeker);

        employer = new User();
        employer.setId(10L);
        employer.setName("Tech Corp");
        employer.setEmail("tech@corp.com");
        employer.setRole("EMPLOYER");

        jobListing = new JobListing();
        jobListing.setId(50L);
        jobListing.setTitle("Frontend Engineer");
        jobListing.setStatus("ACTIVE");
        jobListing.setApprovalStatus("APPROVED");
        jobListing.setEmployer(employer);
    }

    private void stubSuccessfulApplyContext() {
        when(userRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(jobSeeker));
        when(jobListingRepository.findByIdForUpdate(50L)).thenReturn(Optional.of(jobListing));
        when(applicationRepository.existsByJobListingIdAndJobSeekerId(50L, 20L)).thenReturn(false);
        when(uploadedFileRepository.findByStoredFileName("resume.pdf")).thenReturn(Optional.of(seekerResumeFile));
        when(systemSettingService.getSettingValue("MAX_APPLICATIONS_PER_DAY", null)).thenReturn("20");
        when(applicationRepository.countByJobSeekerIdAndAppliedAtGreaterThanEqualAndAppliedAtLessThan(
                eq(20L), any(LocalDateTime.class), any(LocalDateTime.class))).thenReturn(0L);
    }

    @Test
    void applyForJob_Success() {
        ApplicationRequest req = new ApplicationRequest();
        req.setJobListingId(50L);
        req.setCoverLetter("I am an experienced frontend developer.");

        stubSuccessfulApplyContext();
        when(applicationRepository.saveAndFlush(any(Application.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Application created = applicationService.applyForJob(jobSeeker, req);

        assertNotNull(created);
        assertEquals("PENDING", created.getStatus());
        assertEquals(jobSeeker, created.getJobSeeker());
        assertEquals(jobListing, created.getJobListing());
        assertEquals("/api/files/resume.pdf", created.getResumeUrl());
        verify(applicationRepository, times(1)).saveAndFlush(any(Application.class));
        verify(activityLogService, times(1)).logActivity(eq("john@seeker.com"), eq("JOB_SEEKER"), eq("APPLICATION_SUBMITTED"), anyString());
    }

    @Test
    void applyForJob_DatabaseConstraintViolation_DoesNotLogActivity() {
        ApplicationRequest req = new ApplicationRequest();
        req.setJobListingId(50L);

        stubSuccessfulApplyContext();
        when(applicationRepository.saveAndFlush(any(Application.class)))
                .thenThrow(new DataIntegrityViolationException("uk_application_seeker_job"));

        assertThrows(DataIntegrityViolationException.class, () -> applicationService.applyForJob(jobSeeker, req));
        verify(activityLogService, never()).logActivity(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void applyForJob_AlreadyApplied_ThrowsException() {
        ApplicationRequest req = new ApplicationRequest();
        req.setJobListingId(50L);

        when(userRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(jobSeeker));
        when(jobListingRepository.findByIdForUpdate(50L)).thenReturn(Optional.of(jobListing));
        when(applicationRepository.existsByJobListingIdAndJobSeekerId(50L, 20L)).thenReturn(true);

        ConflictException ex = assertThrows(ConflictException.class, () -> {
            applicationService.applyForJob(jobSeeker, req);
        });

        assertTrue(ex.getMessage().contains("already applied"));
        verify(applicationRepository, never()).saveAndFlush(any());
        verify(applicationRepository, never()).save(any());
    }

    @Test
    void applyForJob_JobNotFound_ThrowsException() {
        ApplicationRequest req = new ApplicationRequest();
        req.setJobListingId(999L);

        when(userRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(jobSeeker));
        when(jobListingRepository.findByIdForUpdate(999L)).thenReturn(Optional.empty());

        ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class, () -> {
            applicationService.applyForJob(jobSeeker, req);
        });

        assertTrue(ex.getMessage().contains("Job listing not found"));
    }

    @Test
    void updateApplicationStatus_Success() {
        Application application = new Application();
        application.setId(101L);
        application.setJobSeeker(jobSeeker);
        application.setJobListing(jobListing);
        application.setStatus("PENDING");

        when(applicationRepository.findByIdForUpdate(101L)).thenReturn(Optional.of(application));
        when(applicationRepository.save(any(Application.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Application updated = applicationService.updateApplicationStatus(101L, "SHORTLISTED", employer);

        assertEquals("SHORTLISTED", updated.getStatus());
        verify(activityLogService, times(1)).logActivity(eq("tech@corp.com"), eq("EMPLOYER"), eq("APPLICATION_STATUS_UPDATED"), anyString());
    }

    @Test
    void updateApplicationStatus_NonOwningEmployer_ThrowsAccessDenied() {
        User otherEmployer = new User();
        otherEmployer.setId(99L);
        otherEmployer.setEmail("other@corp.com");
        otherEmployer.setRole("EMPLOYER");

        Application application = new Application();
        application.setId(101L);
        application.setJobSeeker(jobSeeker);
        application.setJobListing(jobListing);
        application.setStatus("PENDING");

        when(applicationRepository.findByIdForUpdate(101L)).thenReturn(Optional.of(application));

        assertThrows(AccessDeniedException.class, () ->
                applicationService.updateApplicationStatus(101L, "SHORTLISTED", otherEmployer));
        verify(applicationRepository, never()).save(any());
    }

    @Test
    void updateApplicationStatus_ByJobSeeker_ThrowsAccessDenied() {
        Application application = new Application();
        application.setId(101L);
        application.setJobSeeker(jobSeeker);
        application.setJobListing(jobListing);
        application.setStatus("PENDING");

        when(applicationRepository.findByIdForUpdate(101L)).thenReturn(Optional.of(application));

        assertThrows(AccessDeniedException.class, () ->
                applicationService.updateApplicationStatus(101L, "ACCEPTED", jobSeeker));
        verify(applicationRepository, never()).save(any());
    }

    @Test
    void hasApplied_ReturnsTrueWhenExists() {
        when(applicationRepository.existsByJobListingIdAndJobSeekerId(50L, 20L)).thenReturn(true);

        boolean applied = applicationService.hasApplied(50L, 20L);

        assertTrue(applied);
    }
}
