package com.company.jobportal.service;

import com.company.jobportal.dto.ApplicationRequest;
import com.company.jobportal.exception.ConflictException;
import com.company.jobportal.exception.ResourceNotFoundException;
import com.company.jobportal.model.Application;
import com.company.jobportal.model.ApplicationStatus;
import com.company.jobportal.model.JobListing;
import com.company.jobportal.model.UploadedFile;
import com.company.jobportal.model.User;
import com.company.jobportal.repository.ApplicationRepository;
import com.company.jobportal.repository.JobListingRepository;
import com.company.jobportal.repository.UploadedFileRepository;
import com.company.jobportal.repository.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
public class ApplicationServiceImpl implements ApplicationService {
    private static final String FILES_URL_PREFIX = "/api/files/";
    private static final String MAX_APPLICATIONS_SETTING_KEY = "MAX_APPLICATIONS_PER_DAY";

    private final ApplicationRepository applicationRepository;
    private final JobListingRepository jobListingRepository;
    private final UserRepository userRepository;
    private final UploadedFileRepository uploadedFileRepository;
    private final SystemSettingService systemSettingService;
    private final ActivityLogService activityLogService;
    private final Clock applicationClock;

    public ApplicationServiceImpl(ApplicationRepository applicationRepository,
                                  JobListingRepository jobListingRepository,
                                  UserRepository userRepository,
                                  UploadedFileRepository uploadedFileRepository,
                                  SystemSettingService systemSettingService,
                                  ActivityLogService activityLogService,
                                  Clock applicationClock) {
        this.applicationRepository = applicationRepository;
        this.jobListingRepository = jobListingRepository;
        this.userRepository = userRepository;
        this.uploadedFileRepository = uploadedFileRepository;
        this.systemSettingService = systemSettingService;
        this.activityLogService = activityLogService;
        this.applicationClock = applicationClock != null ? applicationClock : Clock.systemDefaultZone();
    }

    @Override
    @Transactional
    public Application applyForJob(User jobSeeker, ApplicationRequest request) {
        if (jobSeeker == null || jobSeeker.getId() == null || !"JOB_SEEKER".equalsIgnoreCase(jobSeeker.getRole())) {
            throw new AccessDeniedException("Only authenticated job seekers can submit applications");
        }
        if (request == null || request.getJobListingId() == null) {
            throw new IllegalArgumentException("jobListingId is required");
        }

        // Canonical lock acquisition order: User -> JobListing -> Application
        User lockedSeeker = userRepository.findByIdForUpdate(jobSeeker.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Applicant user not found with ID: " + jobSeeker.getId()));
        if (!"JOB_SEEKER".equalsIgnoreCase(lockedSeeker.getRole())) {
            throw new AccessDeniedException("Only authenticated job seekers can submit applications");
        }

        JobListing jobListing = jobListingRepository.findByIdForUpdate(request.getJobListingId())
                .orElseThrow(() -> new ResourceNotFoundException("Job listing not found with ID: " + request.getJobListingId()));

        if (jobListing.getEmployer() != null && jobListing.getEmployer().getId().equals(lockedSeeker.getId())) {
            throw new AccessDeniedException("Employers cannot apply to their own job listings");
        }
        if (!"ACTIVE".equalsIgnoreCase(jobListing.getStatus())) {
            throw new ConflictException("Job listing is not active for applications (status: " + jobListing.getStatus() + ")");
        }
        if (!"APPROVED".equalsIgnoreCase(jobListing.getApprovalStatus())) {
            throw new ConflictException("Job listing is not approved for applications (approval status: " + jobListing.getApprovalStatus() + ")");
        }

        // Duplicate check precedes daily-limit check so repeat attempts preserve duplicate conflict semantics
        if (applicationRepository.existsByJobListingIdAndJobSeekerId(jobListing.getId(), lockedSeeker.getId())) {
            throw new ConflictException("You have already applied for this position!");
        }

        String validatedResumeUrl = validateAndNormalizeApplicantResume(request.getResumeUrl(), lockedSeeker);
        enforceDailyApplicationLimit(lockedSeeker.getId());

        LocalDateTime now = LocalDateTime.now(applicationClock);
        Application application = new Application();
        application.setJobSeeker(lockedSeeker);
        application.setJobListing(jobListing);
        application.setCoverLetter(request.getCoverLetter());
        application.setResumeUrl(validatedResumeUrl);
        application.setStatus(ApplicationStatus.PENDING.name());
        application.setAppliedAt(now);
        application.setUpdatedAt(now);

        Application saved = applicationRepository.saveAndFlush(application);
        activityLogService.logActivity(lockedSeeker.getEmail(), lockedSeeker.getRole(),
                "APPLICATION_SUBMITTED", "Applied to '" + jobListing.getTitle() + "' at " +
                        (jobListing.getCompanyName() != null ? jobListing.getCompanyName() : jobListing.getEmployer().getName()));
        return saved;
    }

    private String validateAndNormalizeApplicantResume(String requestedResumeUrl, User applicant) {
        String rawResume = (requestedResumeUrl != null && !requestedResumeUrl.trim().isEmpty())
                ? requestedResumeUrl.trim()
                : (applicant.getResumeUrl() != null ? applicant.getResumeUrl().trim() : null);

        if (rawResume == null || rawResume.isEmpty()) {
            throw new IllegalArgumentException("A resume is required to submit an application");
        }

        String storedFileName = extractSafeStoredFileName(rawResume);
        UploadedFile metadata = uploadedFileRepository.findByStoredFileName(storedFileName)
                .orElseThrow(() -> new IllegalArgumentException("Referenced resume file does not exist"));

        if (metadata.getOwner() == null || !metadata.getOwner().getId().equals(applicant.getId())) {
            throw new AccessDeniedException("You cannot apply with a resume owned by another user");
        }

        return FILES_URL_PREFIX + metadata.getStoredFileName();
    }

    private String extractSafeStoredFileName(String rawResume) {
        if (rawResume.contains("://") || rawResume.contains("?") || rawResume.contains("#")
                || rawResume.contains("\0") || rawResume.contains("\\") || rawResume.contains("..")) {
            throw new IllegalArgumentException("Invalid resume URL format");
        }

        String fileName;
        if (rawResume.startsWith(FILES_URL_PREFIX)) {
            fileName = rawResume.substring(FILES_URL_PREFIX.length());
        } else if (rawResume.startsWith("/")) {
            throw new IllegalArgumentException("Invalid resume URL format");
        } else {
            fileName = rawResume;
        }

        if (fileName.isBlank() || fileName.contains("/")) {
            throw new IllegalArgumentException("Invalid resume filename");
        }
        return fileName.trim();
    }

    private void enforceDailyApplicationLimit(Long applicantId) {
        String rawLimit = systemSettingService.getSettingValue(MAX_APPLICATIONS_SETTING_KEY, null);
        if (rawLimit == null || rawLimit.trim().isEmpty()) {
            throw new ConflictException("Applications are unavailable because MAX_APPLICATIONS_PER_DAY is not configured");
        }

        int maxPerDay;
        try {
            maxPerDay = Integer.parseInt(rawLimit.trim());
        } catch (NumberFormatException ex) {
            throw new ConflictException("Applications are unavailable due to invalid MAX_APPLICATIONS_PER_DAY setting");
        }

        if (maxPerDay <= 0) {
            throw new ConflictException("Daily application limit reached (0 applications permitted per day)");
        }

        LocalDate currentDay = LocalDate.now(applicationClock);
        LocalDateTime dayStart = currentDay.atStartOfDay();
        LocalDateTime nextDayStart = currentDay.plusDays(1).atStartOfDay();

        long applicationsToday = applicationRepository
                .countByJobSeekerIdAndAppliedAtGreaterThanEqualAndAppliedAtLessThan(
                        applicantId, dayStart, nextDayStart);
        if (applicationsToday >= maxPerDay) {
            throw new ConflictException("Daily application limit of " + maxPerDay + " applications reached");
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Application> getApplicationById(Long id) {
        return applicationRepository.findById(id);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Application> getApplicationsByJobSeeker(Long jobSeekerId) {
        return applicationRepository.findByJobSeekerIdOrderByAppliedAtDesc(jobSeekerId);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<Application> getApplicationsByJobSeeker(Long jobSeekerId, Pageable pageable) {
        return applicationRepository.findByJobSeekerIdOrderByAppliedAtDesc(jobSeekerId, pageable);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Application> getApplicationsByJobListing(Long jobListingId) {
        return applicationRepository.findByJobListingIdOrderByAppliedAtDesc(jobListingId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Application> getApplicationsByEmployer(Long employerId) {
        return applicationRepository.findByJobListingEmployerIdOrderByAppliedAtDesc(employerId);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<Application> getApplicationsByEmployer(Long employerId, Pageable pageable) {
        return applicationRepository.findByJobListingEmployerIdOrderByAppliedAtDesc(employerId, pageable);
    }

    @Override
    @Transactional
    public Application updateApplicationStatus(Long applicationId, String status, User currentUser) {
        return transitionApplicationStatus(applicationId, status, currentUser, false);
    }

    @Override
    @Transactional
    public Application overrideApplicationStatus(Long applicationId, String status, User adminUser) {
        return transitionApplicationStatus(applicationId, status, adminUser, true);
    }

    private Application transitionApplicationStatus(Long applicationId, String status, User currentUser, boolean explicitAdminOverride) {
        ApplicationStatus targetStatus = ApplicationStatus.parse(status);

        Application application = applicationRepository.findByIdForUpdate(applicationId)
                .orElseThrow(() -> new ResourceNotFoundException("Application not found with ID: " + applicationId));

        boolean isAdmin = currentUser != null && "ADMIN".equalsIgnoreCase(currentUser.getRole());
        boolean isOwningEmployer = currentUser != null
                && application.getJobListing() != null
                && application.getJobListing().getEmployer() != null
                && application.getJobListing().getEmployer().getId().equals(currentUser.getId());

        if (explicitAdminOverride) {
            if (!isAdmin) {
                throw new AccessDeniedException("Only ADMIN users may override application statuses");
            }
        } else if (!isAdmin && !isOwningEmployer) {
            throw new AccessDeniedException("You are not authorized to update this application's status");
        }

        ApplicationStatus currentStatus = application.getStatus() != null
                ? ApplicationStatus.parse(application.getStatus())
                : ApplicationStatus.PENDING;

        if (currentStatus == targetStatus) {
            return application;
        }

        boolean isOverrideTransition;
        if (explicitAdminOverride) {
            isOverrideTransition = true;
        } else if (currentStatus.isTerminal()) {
            if (!isAdmin) {
                throw new ConflictException("Application is in terminal status " + currentStatus.name() + " and cannot be modified");
            }
            isOverrideTransition = true;
        } else if (!currentStatus.canEmployerTransitionTo(targetStatus)) {
            throw new ConflictException("Invalid application status transition from " + currentStatus.name() + " to " + targetStatus.name());
        } else {
            isOverrideTransition = false;
        }

        application.setStatus(targetStatus.name());
        application.setUpdatedAt(LocalDateTime.now(applicationClock));
        Application updated = applicationRepository.save(application);

        String applicantName = application.getJobSeeker() != null ? application.getJobSeeker().getName() : "applicant";
        String eventAction = isOverrideTransition ? "APPLICATION_STATUS_ADMIN_OVERRIDE" : "APPLICATION_STATUS_UPDATED";
        String details = isOverrideTransition
                ? "ADMIN override changed application status from " + currentStatus.name() + " to " + targetStatus.name() + " for " + applicantName
                : "Status changed to " + targetStatus.name() + " for applicant " + applicantName;

        activityLogService.logActivity(currentUser.getEmail(), currentUser.getRole(), eventAction, details);
        return updated;
    }

    @Override
    @Transactional
    public void deleteApplication(Long id) {
        Application application = applicationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Application not found with ID: " + id));
        String actorEmail = application.getJobSeeker() != null ? application.getJobSeeker().getEmail() : "system";
        String actorRole = application.getJobSeeker() != null && application.getJobSeeker().getRole() != null
                ? application.getJobSeeker().getRole()
                : "JOB_SEEKER";
        performApplicationDeletion(application, actorEmail, actorRole);
    }

    @Override
    @Transactional
    public void deleteApplication(Long id, User currentUser) {
        Application application = applicationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Application not found with ID: " + id));
        boolean isAdmin = currentUser != null && "ADMIN".equalsIgnoreCase(currentUser.getRole());
        boolean isOwner = currentUser != null
                && application.getJobSeeker() != null
                && application.getJobSeeker().getId().equals(currentUser.getId());
        if (!isAdmin && !isOwner) {
            throw new AccessDeniedException("You are not authorized to delete this application");
        }
        performApplicationDeletion(application, currentUser.getEmail(), currentUser.getRole());
    }

    private void performApplicationDeletion(Application application, String actorEmail, String actorRole) {
        applicationRepository.deleteById(application.getId());
        String jobTitle = application.getJobListing() != null ? application.getJobListing().getTitle() : "unknown job";
        activityLogService.logActivity(actorEmail, actorRole, "APPLICATION_DELETED",
                "Deleted application for '" + jobTitle + "'");
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasApplied(Long jobListingId, Long jobSeekerId) {
        return applicationRepository.existsByJobListingIdAndJobSeekerId(jobListingId, jobSeekerId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Application> getAllApplications() {
        return applicationRepository.findAll();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<Application> getAllApplications(Pageable pageable) {
        return applicationRepository.findAll(pageable);
    }
}
