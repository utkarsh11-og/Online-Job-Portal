package com.company.jobportal.controller;

import com.company.jobportal.config.PaginationUtils;
import com.company.jobportal.dto.request.JobCreateRequest;
import com.company.jobportal.dto.request.JobUpdateRequest;
import com.company.jobportal.dto.response.JobListingResponse;
import com.company.jobportal.dto.response.PagedResponse;
import com.company.jobportal.exception.ConflictException;
import com.company.jobportal.exception.ResourceNotFoundException;
import com.company.jobportal.mapper.DtoMapper;
import com.company.jobportal.model.JobListing;
import com.company.jobportal.model.User;
import com.company.jobportal.service.DashboardStatsService;
import com.company.jobportal.service.JobListingService;
import com.company.jobportal.service.UserService;
import jakarta.persistence.LockTimeoutException;
import jakarta.validation.Valid;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/jobs")
public class JobListingController {

    private final JobListingService jobListingService;
    private final UserService userService;
    private final DashboardStatsService dashboardStatsService;

    public JobListingController(JobListingService jobListingService,
                                UserService userService,
                                DashboardStatsService dashboardStatsService) {
        this.jobListingService = jobListingService;
        this.userService = userService;
        this.dashboardStatsService = dashboardStatsService;
    }

    private User getAuthenticatedUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated() || "anonymousUser".equals(authentication.getPrincipal())) {
            return null;
        }
        return userService.getUserByEmail(authentication.getName()).orElse(null);
    }

    private boolean isAdmin(User user) {
        return user != null && "ADMIN".equalsIgnoreCase(user.getRole());
    }

    private boolean isJobOwner(JobListing jobListing, User user) {
        return user != null
                && jobListing.getEmployer() != null
                && jobListing.getEmployer().getId().equals(user.getId());
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping
    public ResponseEntity<List<JobListingResponse>> getAllJobListings() {
        return ResponseEntity.ok(DtoMapper.toJobListingResponses(jobListingService.getAllJobListings()));
    }

    @GetMapping("/public")
    public ResponseEntity<?> getPublicJobListings(
            @RequestParam(value = "page", required = false) Integer page,
            @RequestParam(value = "size", required = false) Integer size) {
        if (page == null && size == null) {
            return ResponseEntity.ok(DtoMapper.toJobListingResponses(jobListingService.getApprovedJobListings()));
        }
        return ResponseEntity.ok(PagedResponse.from(
                jobListingService.getApprovedJobListings(PaginationUtils.toPageable(
                        page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")))),
                DtoMapper::toJobListingResponse));
    }

    @GetMapping("/search")
    public ResponseEntity<?> searchJobs(
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "location", required = false) String location,
            @RequestParam(value = "jobType", required = false) String jobType,
            @RequestParam(value = "page", required = false) Integer page,
            @RequestParam(value = "size", required = false) Integer size) {
        if (page == null && size == null) {
            return ResponseEntity.ok(DtoMapper.toJobListingResponses(jobListingService.searchJobs(keyword, location, jobType)));
        }
        return ResponseEntity.ok(PagedResponse.from(
                jobListingService.searchJobs(keyword, location, jobType, PaginationUtils.toPageable(page, size)),
                DtoMapper::toJobListingResponse));
    }

    @PreAuthorize("hasAnyRole('JOB_SEEKER', 'ADMIN')")
    @GetMapping("/recommendations")
    public ResponseEntity<List<JobListingResponse>> getRecommendations() {
        User user = getAuthenticatedUser();
        return ResponseEntity.ok(DtoMapper.toJobListingResponses(jobListingService.getRecommendations(user)));
    }

    @PreAuthorize("hasAnyRole('EMPLOYER', 'ADMIN')")
    @GetMapping("/my")
    public ResponseEntity<?> getMyJobListings(
            @RequestParam(value = "page", required = false) Integer page,
            @RequestParam(value = "size", required = false) Integer size) {
        User employer = getAuthenticatedUser();
        if (employer == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (page == null && size == null) {
            return ResponseEntity.ok(DtoMapper.toJobListingResponses(jobListingService.getJobListingsByEmployerId(employer.getId())));
        }
        return ResponseEntity.ok(PagedResponse.from(
                jobListingService.getJobListingsByEmployerId(employer.getId(), PaginationUtils.toPageable(page, size)),
                DtoMapper::toJobListingResponse));
    }

    @PreAuthorize("hasAnyRole('EMPLOYER', 'ADMIN')")
    @GetMapping("/employer/stats")
    public ResponseEntity<Map<String, Object>> getEmployerStats() {
        User employer = getAuthenticatedUser();
        if (employer == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok(dashboardStatsService.getEmployerStats(employer.getId()));
    }

    @PreAuthorize("hasAnyRole('JOB_SEEKER', 'ADMIN')")
    @GetMapping("/seeker/stats")
    public ResponseEntity<Map<String, Object>> getJobSeekerStats() {
        User seeker = getAuthenticatedUser();
        if (seeker == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok(dashboardStatsService.getJobSeekerStats(seeker.getId()));
    }

    @GetMapping("/{id}")
    public ResponseEntity<JobListingResponse> getJobListingById(@PathVariable("id") Long id) {
        return jobListingService.getJobListingById(id)
                .map(jobListing -> {
                    boolean isPublic = "ACTIVE".equalsIgnoreCase(jobListing.getStatus())
                            && "APPROVED".equalsIgnoreCase(jobListing.getApprovalStatus());
                    if (isPublic) {
                        return ResponseEntity.ok(DtoMapper.toJobListingResponse(jobListing));
                    }
                    User currentUser = getAuthenticatedUser();
                    if (isAdmin(currentUser) || isJobOwner(jobListing, currentUser)) {
                        return ResponseEntity.ok(DtoMapper.toJobListingResponse(jobListing));
                    }
                    return ResponseEntity.status(HttpStatus.FORBIDDEN).<JobListingResponse>build();
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @PreAuthorize("hasAnyRole('EMPLOYER', 'ADMIN')")
    @GetMapping("/employer/{employerId}")
    public ResponseEntity<List<JobListingResponse>> getJobListingsByEmployerId(@PathVariable("employerId") Long employerId) {
        User currentUser = getAuthenticatedUser();
        if (currentUser == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (!isAdmin(currentUser) && !currentUser.getId().equals(employerId)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return ResponseEntity.ok(DtoMapper.toJobListingResponses(jobListingService.getJobListingsByEmployerId(employerId)));
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/status/{status}")
    public ResponseEntity<List<JobListingResponse>> getJobListingsByStatus(@PathVariable("status") String status) {
        return ResponseEntity.ok(DtoMapper.toJobListingResponses(jobListingService.getJobListingsByStatus(status)));
    }

    @PreAuthorize("hasAnyRole('EMPLOYER', 'ADMIN')")
    @PostMapping
    public ResponseEntity<?> createJobListing(@Valid @RequestBody JobCreateRequest request) {
        User employer = getAuthenticatedUser();
        if (employer == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        JobListing jobListing = DtoMapper.toJobListingEntity(request);
        jobListing.setEmployer(employer);
        if (jobListing.getCompanyName() == null || jobListing.getCompanyName().trim().isEmpty()) {
            jobListing.setCompanyName(employer.getName());
        }
        try {
            JobListing createdJobListing = jobListingService.createJobListing(jobListing);
            return ResponseEntity.status(HttpStatus.CREATED).body(DtoMapper.toJobListingResponse(createdJobListing));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        } catch (ResourceNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", ex.getMessage()));
        }
    }

    @PreAuthorize("hasAnyRole('EMPLOYER', 'ADMIN')")
    @PutMapping("/{id}")
    public ResponseEntity<?> updateJobListing(@PathVariable("id") Long id, @Valid @RequestBody JobUpdateRequest request) {
        User currentUser = getAuthenticatedUser();
        if (currentUser == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            JobListing updatedJobListing = jobListingService.updateJobListing(
                    id, DtoMapper.toJobListingEntity(request), currentUser);
            return ResponseEntity.ok(DtoMapper.toJobListingResponse(updatedJobListing));
        } catch (ResourceNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", ex.getMessage()));
        } catch (AccessDeniedException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", ex.getMessage()));
        } catch (ConflictException | PessimisticLockingFailureException | LockTimeoutException ex) {
            String message = (ex instanceof ConflictException)
                    ? ex.getMessage()
                    : "Job update conflicted with a concurrent operation; please retry";
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", message));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @PreAuthorize("hasAnyRole('EMPLOYER', 'ADMIN')")
    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteJobListing(@PathVariable("id") Long id) {
        User currentUser = getAuthenticatedUser();
        if (currentUser == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            jobListingService.deleteJobListing(id, currentUser);
            return ResponseEntity.ok().<Void>build();
        } catch (ResourceNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", ex.getMessage()));
        } catch (AccessDeniedException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", ex.getMessage()));
        } catch (ConflictException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", ex.getMessage()));
        }
    }
}