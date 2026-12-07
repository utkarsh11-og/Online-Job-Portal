package com.company.jobportal.controller;

import com.company.jobportal.config.PaginationUtils;
import com.company.jobportal.dto.ChangePasswordRequest;
import com.company.jobportal.dto.ProfileUpdateRequest;
import com.company.jobportal.dto.request.AdminCreateUserRequest;
import com.company.jobportal.dto.request.AdminUpdateUserRequest;
import com.company.jobportal.dto.response.AdminUserResponse;
import com.company.jobportal.dto.response.PagedResponse;
import com.company.jobportal.dto.response.UserProfileResponse;
import com.company.jobportal.exception.ConflictException;
import com.company.jobportal.exception.ResourceNotFoundException;
import com.company.jobportal.mapper.DtoMapper;
import com.company.jobportal.model.User;
import com.company.jobportal.service.UserAccountService;
import com.company.jobportal.service.UserService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/users")
public class UserController {
    private final UserService userService;
    private final UserAccountService userAccountService;

    public UserController(UserService userService, UserAccountService userAccountService) {
        this.userService = userService;
        this.userAccountService = userAccountService;
    }

    private User getAuthenticatedUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        return userService.getUserByEmail(authentication.getName()).orElse(null);
    }

    @GetMapping("/me")
    public ResponseEntity<UserProfileResponse> getMyProfile() {
        User user = getAuthenticatedUser();
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok(DtoMapper.toUserProfileResponse(user));
    }

    @PutMapping("/profile")
    public ResponseEntity<UserProfileResponse> updateProfile(@Valid @RequestBody ProfileUpdateRequest request) {
        User user = getAuthenticatedUser();
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        User updated = userAccountService.updateProfileWithActivity(user, request);
        return ResponseEntity.ok(DtoMapper.toUserProfileResponse(updated));
    }

    @PutMapping("/password")
    public ResponseEntity<?> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        User user = getAuthenticatedUser();
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            userAccountService.changePasswordWithActivity(user, request.getCurrentPassword(), request.getNewPassword());
            return ResponseEntity.ok(Map.of("message", "Password updated successfully"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping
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

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/{id}")
    public ResponseEntity<AdminUserResponse> getUserById(@PathVariable("id") Long id) {
        return userService.getUserById(id)
                .map(DtoMapper::toAdminUserResponse)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/email/{email}")
    public ResponseEntity<AdminUserResponse> getUserByEmail(@PathVariable("email") String email) {
        return userService.getUserByEmail(email)
                .map(DtoMapper::toAdminUserResponse)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping
    public ResponseEntity<?> createUser(@Valid @RequestBody AdminCreateUserRequest request) {
        if (request.getPassword() == null || request.getPassword().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Password is required"));
        }
        User createdUser = userService.createUser(DtoMapper.toUserEntity(request));
        return ResponseEntity.status(HttpStatus.CREATED).body(DtoMapper.toAdminUserResponse(createdUser));
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/{id}")
    public ResponseEntity<AdminUserResponse> updateUser(@PathVariable("id") Long id, @Valid @RequestBody AdminUpdateUserRequest userDetails) {
        return userService.getUserById(id)
                .map(user -> {
                    user.setName(userDetails.getName());
                    user.setEmail(userDetails.getEmail());
                    String rawNewPassword = (userDetails.getPassword() != null && !userDetails.getPassword().isBlank())
                            ? userDetails.getPassword()
                            : null;
                    if (userDetails.getRole() != null) {
                        user.setRole(userDetails.getRole());
                    }
                    if (userDetails.getHeadline() != null) {
                        user.setHeadline(userDetails.getHeadline());
                    }
                    if (userDetails.getSkills() != null) {
                        user.setSkills(userDetails.getSkills());
                    }
                    if (userDetails.getResumeUrl() != null) {
                        user.setResumeUrl(userDetails.getResumeUrl());
                    }
                    if (userDetails.getPhone() != null) {
                        user.setPhone(userDetails.getPhone());
                    }
                    User updatedUser = userService.updateUser(user, rawNewPassword);
                    return ResponseEntity.ok(DtoMapper.toAdminUserResponse(updatedUser));
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteUser(@PathVariable("id") Long id) {
        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            String actorEmail = (authentication != null && authentication.isAuthenticated()
                    && authentication.getName() != null
                    && !"anonymousUser".equals(authentication.getName()))
                    ? authentication.getName()
                    : "admin@jobportal.com";
            userAccountService.deleteUserByAdmin(id, actorEmail);
            return ResponseEntity.ok().<Void>build();
        } catch (ResourceNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", ex.getMessage()));
        } catch (ConflictException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", ex.getMessage()));
        }
    }
}