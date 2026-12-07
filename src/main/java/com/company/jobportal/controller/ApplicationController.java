package com.company.jobportal.controller;

import com.company.jobportal.config.PaginationUtils;
import com.company.jobportal.dto.ApplicationRequest;
import com.company.jobportal.dto.request.ApplicationStatusUpdateRequest;
import com.company.jobportal.dto.response.ApplicationResponse;
import com.company.jobportal.dto.response.PagedResponse;
import com.company.jobportal.exception.ConflictException;
import com.company.jobportal.exception.ResourceNotFoundException;
import com.company.jobportal.mapper.DtoMapper;
import com.company.jobportal.model.Application;
import com.company.jobportal.model.User;
import com.company.jobportal.service.ApplicationService;
import com.company.jobportal.service.JobListingService;
import com.company.jobportal.service.UserService;
import jakarta.persistence.LockTimeoutException;
import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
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
@RequestMapping("/api/applications")
public class ApplicationController {

    private final ApplicationService applicationService;
    private final JobListingService jobListingService;
    private final UserService userService;

    public ApplicationController(ApplicationService applicationService,
                                 JobListingService jobListingService,
                                 UserService userService) {
        this.applicationService = applicationService;
        this.jobListingService = jobListingService;
        this.userService = userService;
    }

    private boolean isAdmin(User user) {
        return user != null && "ADMIN".equalsIgnoreCase(user.getRole());
    }

    private boolean isApplicationOwner(Application application, User user) {
        return user != null
                && application.getJobSeeker() != null
                && application.getJobSeeker().getId().equals(user.getId());
    }

    private boolean isJobEmployer(Application application, User user) {
        return user != null
                && application.getJobListing() != null
                && application.getJobListing().getEmployer() != null
                && application.getJobListing().getEmployer().getId().equals(user.getId());
    }

    private User getCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new RuntimeException("User not authenticated");
        }
        return userService.getUserByEmail(authentication.getName())
                .orElseThrow(() -> new RuntimeException("User not found: " + authentication.getName()));
    }

    @PreAuthorize("hasRole('JOB_SEEKER')")
    @PostMapping
    public ResponseEntity<?> applyForJob(@Valid @RequestBody ApplicationRequest request) {
        User currentUser = getCurrentUser();
        try {
            Application application = applicationService.applyForJob(currentUser, request);
            return ResponseEntity.status(HttpStatus.CREATED).body(DtoMapper.toApplicationResponse(application));
        } catch (DataIntegrityViolationException e) {
            if (isDuplicateApplicationConstraint(e)
                    || (request != null && request.getJobListingId() != null
                    && applicationService.hasApplied(request.getJobListingId(), currentUser.getId()))) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(Map.of("error", "You have already applied for this position!"));
            }
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid application data"));
        } catch (ResourceNotFoundException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        } catch (AccessDeniedException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", e.getMessage()));
        } catch (ConflictException | PessimisticLockingFailureException | LockTimeoutException e) {
            String message = (e instanceof ConflictException)
                    ? e.getMessage()
                    : "Application could not be processed due to a concurrent update; please retry";
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", message));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    private boolean isDuplicateApplicationConstraint(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            String message = current.getMessage();
            if (message != null) {
                String lower = message.toLowerCase();
                if (lower.contains("uk_application_seeker_job")
                        || lower.contains("unique index or primary key violation")
                        || lower.contains("duplicate entry")
                        || lower.contains("duplicate key value violates unique constraint")) {
                    return true;
                }
            }
            current = current.getCause();
        }
        return false;
    }

    @PreAuthorize("hasRole('JOB_SEEKER')")
    @GetMapping("/seeker")
    public ResponseEntity<?> getMyApplications(
            @RequestParam(value = "page", required = false) Integer page,
            @RequestParam(value = "size", required = false) Integer size) {
        User currentUser = getCurrentUser();
        if (page == null && size == null) {
            return ResponseEntity.ok(DtoMapper.toApplicationResponses(
                    applicationService.getApplicationsByJobSeeker(currentUser.getId())));
        }
        return ResponseEntity.ok(PagedResponse.from(
                applicationService.getApplicationsByJobSeeker(currentUser.getId(), PaginationUtils.toPageable(page, size)),
                DtoMapper::toApplicationResponse));
    }

    @PreAuthorize("hasAnyRole('EMPLOYER', 'ADMIN')")
    @GetMapping("/employer")
    public ResponseEntity<?> getEmployerApplications(
            @RequestParam(value = "page", required = false) Integer page,
            @RequestParam(value = "size", required = false) Integer size) {
        User currentUser = getCurrentUser();
        if (page == null && size == null) {
            return ResponseEntity.ok(DtoMapper.toApplicationResponses(
                    applicationService.getApplicationsByEmployer(currentUser.getId())));
        }
        return ResponseEntity.ok(PagedResponse.from(
                applicationService.getApplicationsByEmployer(currentUser.getId(), PaginationUtils.toPageable(page, size)),
                DtoMapper::toApplicationResponse));
    }

    @PreAuthorize("hasAnyRole('EMPLOYER', 'ADMIN')")
    @GetMapping("/job/{jobId}")
    public ResponseEntity<List<ApplicationResponse>> getApplicationsByJob(@PathVariable("jobId") Long jobId) {
        User currentUser = getCurrentUser();
        return jobListingService.getJobListingById(jobId)
                .map(job -> {
                    boolean isOwningEmployer = job.getEmployer() != null
                            && job.getEmployer().getId().equals(currentUser.getId());
                    if (!isAdmin(currentUser) && !isOwningEmployer) {
                        return ResponseEntity.status(HttpStatus.FORBIDDEN).<List<ApplicationResponse>>build();
                    }
                    return ResponseEntity.ok(DtoMapper.toApplicationResponses(
                            applicationService.getApplicationsByJobListing(jobId)));
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApplicationResponse> getApplicationById(@PathVariable("id") Long id) {
        User currentUser = getCurrentUser();
        return applicationService.getApplicationById(id)
                .map(application -> {
                    if (!isAdmin(currentUser) && !isApplicationOwner(application, currentUser)
                            && !isJobEmployer(application, currentUser)) {
                        return ResponseEntity.status(HttpStatus.FORBIDDEN).<ApplicationResponse>build();
                    }
                    return ResponseEntity.ok(DtoMapper.toApplicationResponse(application));
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @PreAuthorize("hasAnyRole('EMPLOYER', 'ADMIN')")
    @PutMapping("/{id}/status")
    public ResponseEntity<?> updateStatus(@PathVariable("id") Long id, @Valid @RequestBody ApplicationStatusUpdateRequest body) {
        try {
            User currentUser = getCurrentUser();
            String status = body != null ? body.getStatus() : null;
            if (status == null || status.trim().isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "Status is required"));
            }
            Application updated = applicationService.updateApplicationStatus(id, status, currentUser);
            return ResponseEntity.ok(DtoMapper.toApplicationResponse(updated));
        } catch (ResourceNotFoundException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        } catch (AccessDeniedException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", e.getMessage()));
        } catch (ConflictException | PessimisticLockingFailureException | LockTimeoutException e) {
            String message = (e instanceof ConflictException)
                    ? e.getMessage()
                    : "Application status update conflicted with a concurrent operation; please retry";
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", message));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PreAuthorize("hasRole('JOB_SEEKER')")
    @GetMapping("/check/{jobId}")
    public ResponseEntity<Map<String, Boolean>> checkApplicationStatus(@PathVariable("jobId") Long jobId) {
        try {
            User currentUser = getCurrentUser();
            boolean applied = applicationService.hasApplied(jobId, currentUser.getId());
            return ResponseEntity.ok(Map.of("applied", applied));
        } catch (Exception e) {
            return ResponseEntity.ok(Map.of("applied", false));
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteApplication(@PathVariable("id") Long id) {
        try {
            User currentUser = getCurrentUser();
            applicationService.deleteApplication(id, currentUser);
            return ResponseEntity.ok().<Void>build();
        } catch (ResourceNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", ex.getMessage()));
        } catch (AccessDeniedException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", ex.getMessage()));
        }
    }
}
