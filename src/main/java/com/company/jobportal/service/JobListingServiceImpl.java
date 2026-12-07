package com.company.jobportal.service;

import com.company.jobportal.exception.ConflictException;
import com.company.jobportal.exception.ResourceNotFoundException;
import com.company.jobportal.model.ApprovalStatus;
import com.company.jobportal.model.JobListing;
import com.company.jobportal.model.JobStatus;
import com.company.jobportal.model.User;
import com.company.jobportal.repository.ApplicationRepository;
import com.company.jobportal.repository.JobListingRepository;
import com.company.jobportal.repository.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class JobListingServiceImpl implements JobListingService {

    private final JobListingRepository jobListingRepository;
    private final UserRepository userRepository;
    private final SystemSettingService systemSettingService;
    private final ActivityLogService activityLogService;
    private final ApplicationRepository applicationRepository;
    private final MessageService messageService;

    public JobListingServiceImpl(JobListingRepository jobListingRepository,
                                 UserRepository userRepository,
                                 SystemSettingService systemSettingService,
                                 ActivityLogService activityLogService,
                                 ApplicationRepository applicationRepository,
                                 MessageService messageService) {
        this.jobListingRepository = jobListingRepository;
        this.userRepository = userRepository;
        this.systemSettingService = systemSettingService;
        this.activityLogService = activityLogService;
        this.applicationRepository = applicationRepository;
        this.messageService = messageService;
    }

    @Override
    @Transactional
    public JobListing createJobListing(JobListing jobListing) {
        if (jobListing.getEmployer() != null && jobListing.getEmployer().getId() != null) {
            User employer = userRepository.findById(jobListing.getEmployer().getId())
                    .orElseThrow(() -> new RuntimeException("Employer not found"));
            jobListing.setEmployer(employer);
            if (jobListing.getCompanyName() == null || jobListing.getCompanyName().trim().isEmpty()) {
                jobListing.setCompanyName(employer.getName());
            }
        }

        // Validate initial lifecycle status; new listings default to ACTIVE and cannot start as FILLED
        if (jobListing.getStatus() == null) {
            jobListing.setStatus(JobStatus.ACTIVE.name());
        } else {
            JobStatus initialStatus = JobStatus.parse(jobListing.getStatus());
            if (initialStatus == JobStatus.FILLED) {
                throw new IllegalArgumentException("New job listings cannot be created directly as FILLED");
            }
            jobListing.setStatus(initialStatus.name());
        }

        // Check if auto-approval is enabled
        String autoApprove = systemSettingService.getSettingValue("AUTO_APPROVE_JOBS", "true");
        if ("true".equalsIgnoreCase(autoApprove)) {
            jobListing.setApprovalStatus(ApprovalStatus.APPROVED.name());
        } else {
            jobListing.setApprovalStatus(ApprovalStatus.PENDING.name());
        }

        JobListing saved = jobListingRepository.save(jobListing);
        String employerEmail = saved.getEmployer() != null ? saved.getEmployer().getEmail() : "employer";
        activityLogService.logActivity(employerEmail, "EMPLOYER", "JOB_POSTED",
                "Created job listing: " + saved.getTitle() + " (Approval: " + saved.getApprovalStatus() + ")");
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<JobListing> getJobListingById(Long id) {
        return jobListingRepository.findById(id);
    }

    @Override
    @Transactional(readOnly = true)
    public List<JobListing> getAllJobListings() {
        return jobListingRepository.findAll();
    }

    @Override
    @Transactional(readOnly = true)
    public List<JobListing> getJobListingsByEmployerId(Long employerId) {
        return jobListingRepository.findByEmployerIdOrderByCreatedAtDesc(employerId);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<JobListing> getJobListingsByEmployerId(Long employerId, Pageable pageable) {
        return jobListingRepository.findByEmployerIdOrderByCreatedAtDesc(employerId, pageable);
    }

    @Override
    @Transactional(readOnly = true)
    public List<JobListing> getJobListingsByStatus(String status) {
        return jobListingRepository.findByStatus(status);
    }

    @Override
    @Transactional(readOnly = true)
    public List<JobListing> getApprovedJobListings() {
        return jobListingRepository.findByStatusAndApprovalStatus("ACTIVE", "APPROVED");
    }

    @Override
    @Transactional(readOnly = true)
    public Page<JobListing> getApprovedJobListings(Pageable pageable) {
        return jobListingRepository.findByStatusAndApprovalStatus("ACTIVE", "APPROVED", pageable);
    }

    @Override
    @Transactional(readOnly = true)
    public List<JobListing> getPendingJobListings() {
        return jobListingRepository.findByApprovalStatus("PENDING");
    }

    @Override
    @Transactional(readOnly = true)
    public List<JobListing> searchJobs(String keyword, String location, String jobType) {
        String kw = (keyword != null && !keyword.trim().isEmpty()) ? keyword.trim() : null;
        String loc = (location != null && !location.trim().isEmpty()) ? location.trim() : null;
        String jt = (jobType != null && !jobType.trim().isEmpty()) ? jobType.trim() : null;
        return jobListingRepository.searchJobs(kw, loc, jt);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<JobListing> searchJobs(String keyword, String location, String jobType, Pageable pageable) {
        String kw = (keyword != null && !keyword.trim().isEmpty()) ? keyword.trim() : null;
        String loc = (location != null && !location.trim().isEmpty()) ? location.trim() : null;
        String jt = (jobType != null && !jobType.trim().isEmpty()) ? jobType.trim() : null;
        return jobListingRepository.searchJobs(kw, loc, jt, pageable);
    }

    @Override
    @Transactional(readOnly = true)
    public List<JobListing> getRecommendations(User jobSeeker) {
        List<JobListing> activeJobs = getApprovedJobListings();
        if (jobSeeker == null || ((jobSeeker.getSkills() == null || jobSeeker.getSkills().trim().isEmpty())
                && (jobSeeker.getHeadline() == null || jobSeeker.getHeadline().trim().isEmpty()))) {
            return activeJobs.stream().limit(6).collect(Collectors.toList());
        }

        List<String> userKeywords = new ArrayList<>();
        if (jobSeeker.getSkills() != null) {
            Arrays.stream(jobSeeker.getSkills().split("[,;\\s]+"))
                    .map(s -> s.trim())
                    .filter(s -> !s.isEmpty())
                    .map(s -> s.toLowerCase())
                    .forEach(userKeywords::add);
        }
        if (jobSeeker.getHeadline() != null) {
            Arrays.stream(jobSeeker.getHeadline().split("[,;\\s]+"))
                    .map(s -> s.trim())
                    .filter(s -> s.length() > 2)
                    .map(s -> s.toLowerCase())
                    .forEach(userKeywords::add);
        }

        // Rank jobs based on keyword match in title, requirements, description
        return activeJobs.stream()
                .sorted((j1, j2) -> {
                    long score1 = countMatches(j1, userKeywords);
                    long score2 = countMatches(j2, userKeywords);
                    return Long.compare(score2, score1);
                })
                .limit(10)
                .collect(Collectors.toList());
    }

    private long countMatches(JobListing job, List<String> keywords) {
        String text = (job.getTitle() + " " + job.getDescription() + " " + job.getRequirements()).toLowerCase();
        return keywords.stream().filter(text::contains).count();
    }

    @Override
    @Transactional
    public JobListing updateApprovalStatus(Long id, String approvalStatus) {
        ApprovalStatus targetApproval = ApprovalStatus.parse(approvalStatus);
        JobListing job = jobListingRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Job listing not found with ID: " + id));

        ApprovalStatus currentApproval = job.getApprovalStatus() != null
                ? ApprovalStatus.parse(job.getApprovalStatus())
                : ApprovalStatus.PENDING;

        if (currentApproval == targetApproval) {
            return job;
        }
        if (!currentApproval.canAdminTransitionTo(targetApproval)) {
            throw new ConflictException("Invalid job approval transition from " + currentApproval.name() + " to " + targetApproval.name());
        }

        job.setApprovalStatus(targetApproval.name());
        JobListing updated = jobListingRepository.save(job);
        activityLogService.logActivity("admin", "ADMIN", "JOB_APPROVAL_UPDATED",
                "Job '" + job.getTitle() + "' was " + targetApproval.name().toLowerCase());
        return updated;
    }

    @Override
    @Transactional
    public JobListing updateJobListing(JobListing jobListing) {
        return jobListingRepository.save(jobListing);
    }

    @Override
    @Transactional
    public JobListing updateJobListing(Long id, JobListing details, User currentUser) {
        if (currentUser == null || currentUser.getId() == null) {
            throw new AccessDeniedException("Authentication required to update a job listing");
        }

        JobListing existing = jobListingRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Job listing not found with ID: " + id));

        boolean isAdmin = "ADMIN".equalsIgnoreCase(currentUser.getRole());
        boolean isOwner = existing.getEmployer() != null && existing.getEmployer().getId().equals(currentUser.getId());
        if (!isAdmin && !isOwner) {
            throw new AccessDeniedException("You are not authorized to update this job listing");
        }

        boolean materialChanged = applyMaterialUpdates(existing, details);
        String previousStatus = existing.getStatus();
        boolean statusChanged = applyJobStatusUpdate(existing, details);

        ApprovalStatus currentApproval = existing.getApprovalStatus() != null
                ? ApprovalStatus.parse(existing.getApprovalStatus())
                : ApprovalStatus.PENDING;

        boolean approvalResetToPending = false;
        if (currentApproval == ApprovalStatus.REJECTED) {
            existing.setApprovalStatus(ApprovalStatus.PENDING.name());
            approvalResetToPending = true;
        } else if (currentApproval == ApprovalStatus.APPROVED && materialChanged) {
            existing.setApprovalStatus(ApprovalStatus.PENDING.name());
            approvalResetToPending = true;
        }

        JobListing saved = jobListingRepository.save(existing);

        if (statusChanged) {
            activityLogService.logActivity(currentUser.getEmail(), currentUser.getRole(),
                    "JOB_STATUS_UPDATED",
                    "Changed job '" + saved.getTitle() + "' status from " + previousStatus + " to " + saved.getStatus());
        }
        if (approvalResetToPending) {
            activityLogService.logActivity(currentUser.getEmail(), currentUser.getRole(),
                    "JOB_APPROVAL_UPDATED",
                    "Job '" + saved.getTitle() + "' approval reset to PENDING after update");
        }
        return saved;
    }

    private boolean applyMaterialUpdates(JobListing existing, JobListing details) {
        boolean changed = false;
        if (details == null) {
            return false;
        }
        if (details.getTitle() != null) {
            String nextTitle = details.getTitle().trim();
            if (nextTitle.isEmpty()) {
                throw new IllegalArgumentException("Job title cannot be blank");
            }
            if (!Objects.equals(existing.getTitle(), nextTitle)) {
                existing.setTitle(nextTitle);
                changed = true;
            }
        }
        if (details.getDescription() != null) {
            String nextDescription = details.getDescription().trim();
            if (nextDescription.isEmpty()) {
                throw new IllegalArgumentException("Job description cannot be blank");
            }
            if (!Objects.equals(existing.getDescription(), nextDescription)) {
                existing.setDescription(nextDescription);
                changed = true;
            }
        }
        if (details.getRequirements() != null) {
            String nextRequirements = details.getRequirements().trim();
            if (nextRequirements.isEmpty()) {
                throw new IllegalArgumentException("Job requirements cannot be blank");
            }
            if (!Objects.equals(existing.getRequirements(), nextRequirements)) {
                existing.setRequirements(nextRequirements);
                changed = true;
            }
        }
        if (details.getSalary() != null && !Objects.equals(existing.getSalary(), details.getSalary())) {
            existing.setSalary(details.getSalary());
            changed = true;
        }
        if (details.getCompanyName() != null && !Objects.equals(existing.getCompanyName(), details.getCompanyName())) {
            existing.setCompanyName(details.getCompanyName());
            changed = true;
        }
        if (details.getLocation() != null && !Objects.equals(existing.getLocation(), details.getLocation())) {
            existing.setLocation(details.getLocation());
            changed = true;
        }
        if (details.getJobType() != null && !Objects.equals(existing.getJobType(), details.getJobType())) {
            existing.setJobType(details.getJobType());
            changed = true;
        }
        return changed;
    }

    private boolean applyJobStatusUpdate(JobListing existing, JobListing details) {
        if (details == null || details.getStatus() == null) {
            return false;
        }
        JobStatus currentStatus = existing.getStatus() != null
                ? JobStatus.parse(existing.getStatus())
                : JobStatus.ACTIVE;
        JobStatus targetStatus = JobStatus.parse(details.getStatus());

        if (currentStatus == targetStatus) {
            return false;
        }
        if (!currentStatus.canTransitionTo(targetStatus)) {
            throw new ConflictException("Invalid job status transition from " + currentStatus.name() + " to " + targetStatus.name());
        }
        existing.setStatus(targetStatus.name());
        return true;
    }

    @Override
    @Transactional
    public void deleteJobListing(Long id) {
        JobListing job = jobListingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Job listing not found with ID: " + id));
        String actorEmail = job.getEmployer() != null ? job.getEmployer().getEmail() : "admin@jobportal.com";
        String actorRole = job.getEmployer() != null && job.getEmployer().getRole() != null
                ? job.getEmployer().getRole()
                : "ADMIN";
        performJobDeletion(job, actorEmail, actorRole);
    }

    @Override
    @Transactional
    public void deleteJobListing(Long id, User currentUser) {
        JobListing job = jobListingRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Job listing not found with ID: " + id));
        boolean isAdmin = currentUser != null && "ADMIN".equalsIgnoreCase(currentUser.getRole());
        boolean isOwner = currentUser != null
                && job.getEmployer() != null
                && job.getEmployer().getId().equals(currentUser.getId());
        if (!isAdmin && !isOwner) {
            throw new AccessDeniedException("You are not authorized to delete this job listing");
        }
        performJobDeletion(job, currentUser.getEmail(), currentUser.getRole());
    }

    private void performJobDeletion(JobListing job, String actorEmail, String actorRole) {
        if (applicationRepository.countByJobListingId(job.getId()) > 0) {
            throw new ConflictException("Cannot delete job listing that already has applications");
        }
        messageService.detachJobListing(job.getId());
        jobListingRepository.deleteById(job.getId());
        activityLogService.logActivity(actorEmail, actorRole, "JOB_DELETED",
                "Deleted job listing: " + job.getTitle());
    }
}