package com.company.jobportal.controller;

import com.company.jobportal.config.PaginationUtils;
import com.company.jobportal.dto.request.AdminCreateUserRequest;
import com.company.jobportal.dto.request.AdminUpdateUserRequest;
import com.company.jobportal.dto.request.ApplicationStatusUpdateRequest;
import com.company.jobportal.dto.request.JobApprovalUpdateRequest;
import com.company.jobportal.dto.response.ActivityLogResponse;
import com.company.jobportal.dto.response.AdminUserMutationResponse;
import com.company.jobportal.dto.response.AdminUserResponse;
import com.company.jobportal.dto.response.ApplicationResponse;
import com.company.jobportal.dto.response.JobListingResponse;
import com.company.jobportal.dto.response.PagedResponse;
import com.company.jobportal.exception.ConflictException;
import com.company.jobportal.exception.ResourceNotFoundException;
import com.company.jobportal.mapper.DtoMapper;
import com.company.jobportal.model.Application;
import com.company.jobportal.model.JobListing;
import com.company.jobportal.model.User;
import com.company.jobportal.service.ActivityLogService;
import com.company.jobportal.service.ApplicationService;
import com.company.jobportal.service.DashboardStatsService;
import com.company.jobportal.service.JobListingService;
import com.company.jobportal.service.UserAccountService;
import com.company.jobportal.service.UserService;
import com.company.jobportal.service.WebSocketTicketService;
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
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {
    private final DashboardStatsService dashboardStatsService;
    private final ActivityLogService activityLogService;
    private final JobListingService jobListingService;
    private final ApplicationService applicationService;
    private final UserService userService;
    private final UserAccountService userAccountService;
    private final WebSocketTicketService webSocketTicketService;

    public AdminController(DashboardStatsService dashboardStatsService,
                           ActivityLogService activityLogService,
                           JobListingService jobListingService,
                           ApplicationService applicationService,
                           UserService userService,
                           UserAccountService userAccountService,
                           WebSocketTicketService webSocketTicketService) {
        this.dashboardStatsService = dashboardStatsService;
        this.activityLogService = activityLogService;
        this.jobListingService = jobListingService;
        this.applicationService = applicationService;
        this.userService = userService;
        this.userAccountService = userAccountService;
        this.webSocketTicketService = webSocketTicketService;
    }

    @PostMapping("/ws-ticket")
    public ResponseEntity<?> issueWebSocketTicket() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return ResponseEntity.status(org.springframework.http.HttpStatus.UNAUTHORIZED).build();
        }
        boolean isAdmin = authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        if (!isAdmin) {
            return ResponseEntity.status(org.springframework.http.HttpStatus.FORBIDDEN).build();
        }
        String ticket = webSocketTicketService.issueTicket(authentication.getName(), "ROLE_ADMIN");
        return ResponseEntity.ok(Map.of(
                "ticket", ticket,
                "expiresInSeconds", 30
        ));
    }

    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> getStats() {
        return ResponseEntity.ok(dashboardStatsService.getAdminStats());
    }

    @GetMapping({"/activities", "/activity-logs"})
    public ResponseEntity<?> getRecentActivities(
            @RequestParam(value = "page", required = false) Integer page,
            @RequestParam(value = "size", required = false) Integer size) {
        if (page == null && size == null) {
            return ResponseEntity.ok(DtoMapper.toActivityLogResponses(activityLogService.getRecentActivities()));
        }
        return ResponseEntity.ok(PagedResponse.from(
                activityLogService.getActivities(PaginationUtils.toPageable(page, size)),
                DtoMapper::toActivityLogResponse));
    }

    @GetMapping("/jobs/pending")
    public ResponseEntity<List<JobListingResponse>> getPendingJobs() {
        return ResponseEntity.ok(DtoMapper.toJobListingResponses(jobListingService.getPendingJobListings()));
    }

    @PutMapping("/jobs/{id}/approval")
    public ResponseEntity<?> updateJobApproval(@PathVariable("id") Long id, @Valid @RequestBody JobApprovalUpdateRequest body) {
        String approvalStatus = body != null ? body.getApprovalStatus() : null;
        if (approvalStatus == null || approvalStatus.trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "approvalStatus is required"));
        }
        try {
            JobListing updated = jobListingService.updateApprovalStatus(id, approvalStatus);
            return ResponseEntity.ok(DtoMapper.toJobListingResponse(updated));
        } catch (ResourceNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", ex.getMessage()));
        } catch (ConflictException | PessimisticLockingFailureException | LockTimeoutException ex) {
            String message = (ex instanceof ConflictException)
                    ? ex.getMessage()
                    : "Approval update conflicted with a concurrent operation; please retry";
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", message));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @GetMapping("/applications")
    public ResponseEntity<?> getAllApplications(
            @RequestParam(value = "page", required = false) Integer page,
            @RequestParam(value = "size", required = false) Integer size) {
        if (page == null && size == null) {
            return ResponseEntity.ok(DtoMapper.toApplicationResponses(applicationService.getAllApplications()));
        }
        return ResponseEntity.ok(PagedResponse.from(
                applicationService.getAllApplications(PaginationUtils.toPageable(
                        page, size, Sort.by(Sort.Order.desc("appliedAt"), Sort.Order.desc("id")))),
                DtoMapper::toApplicationResponse));
    }

    @PutMapping("/applications/{id}/status")
    public ResponseEntity<?> overrideApplicationStatus(@PathVariable("id") Long id, @Valid @RequestBody ApplicationStatusUpdateRequest body) {
        String status = body != null ? body.getStatus() : null;
        if (status == null || status.trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "status is required"));
        }
        User adminUser = userService.getUserByEmail(resolveAdminActorEmail()).orElse(null);
        if (adminUser == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            Application updated = applicationService.overrideApplicationStatus(id, status, adminUser);
            return ResponseEntity.ok(DtoMapper.toApplicationResponse(updated));
        } catch (ResourceNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", ex.getMessage()));
        } catch (AccessDeniedException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", ex.getMessage()));
        } catch (ConflictException | PessimisticLockingFailureException | LockTimeoutException ex) {
            String message = (ex instanceof ConflictException)
                    ? ex.getMessage()
                    : "Application override conflicted with a concurrent operation; please retry";
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", message));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @GetMapping("/users")
    public ResponseEntity<?> getAllUsers(
            @RequestParam(value = "page", required = false) Integer page,
            @RequestParam(value = "size", required = false) Integer size) {
        if (page == null && size == null) {
            List<User> users = userService.getAllUsers();
            return ResponseEntity.ok(DtoMapper.toAdminUserResponses(users));
        }
        return ResponseEntity.ok(PagedResponse.from(
                userService.getAllUsers(PaginationUtils.toPageable(page, size, Sort.by(Sort.Order.asc("id")))),
                DtoMapper::toAdminUserResponse));
    }

    @GetMapping("/users/{id}")
    public ResponseEntity<AdminUserResponse> getUserById(@PathVariable("id") Long id) {
        return userService.getUserById(id)
                .map(DtoMapper::toAdminUserResponse)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/users")
    public ResponseEntity<?> createUser(@Valid @RequestBody AdminCreateUserRequest request) {
        if (request.getName() == null || request.getName().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Name is required"));
        }
        if (request.getEmail() == null || request.getEmail().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Email is required"));
        }
        if (userService.getUserByEmail(request.getEmail().trim()).isPresent()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Email is already registered"));
        }
        if (request.getPassword() == null || request.getPassword().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Password is required"));
        }
        if (request.getRole() == null || request.getRole().trim().isEmpty()) {
            request.setRole("JOB_SEEKER");
        } else {
            request.setRole(request.getRole().trim().toUpperCase());
        }
        User created = userAccountService.createUserByAdmin(DtoMapper.toUserEntity(request), resolveAdminActorEmail());
        return ResponseEntity.status(HttpStatus.CREATED).body(AdminUserMutationResponse.builder()
                .message("User created successfully")
                .user(DtoMapper.toAdminUserResponse(created))
                .build());
    }

    @PutMapping("/users/{id}")
    public ResponseEntity<AdminUserMutationResponse> updateUser(@PathVariable("id") Long id, @Valid @RequestBody AdminUpdateUserRequest userDetails) {
        return userAccountService.updateUserByAdmin(id, DtoMapper.toUserEntity(userDetails), resolveAdminActorEmail())
                .map(updated -> ResponseEntity.ok(AdminUserMutationResponse.builder()
                        .message("User updated successfully")
                        .user(DtoMapper.toAdminUserResponse(updated))
                        .build()))
                .orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping("/users/{id}")
    public ResponseEntity<?> deleteUser(@PathVariable("id") Long id) {
        try {
            userAccountService.deleteUserByAdmin(id, resolveAdminActorEmail());
            return ResponseEntity.ok(Map.of("message", "User deleted successfully"));
        } catch (ResourceNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", ex.getMessage()));
        } catch (ConflictException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", ex.getMessage()));
        }
    }

    private String resolveAdminActorEmail() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
                && authentication.getName() != null
                && !"anonymousUser".equals(authentication.getName())) {
            return authentication.getName();
        }
        return "admin@jobportal.com";
    }
}
