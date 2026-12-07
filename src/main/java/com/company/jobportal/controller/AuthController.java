package com.company.jobportal.controller;

import com.company.jobportal.dto.request.LoginRequest;
import com.company.jobportal.dto.request.RegisterRequest;
import com.company.jobportal.dto.response.AuthLoginResponse;
import com.company.jobportal.dto.response.UserProfileResponse;
import com.company.jobportal.mapper.DtoMapper;
import com.company.jobportal.model.User;
import com.company.jobportal.service.ActivityLogService;
import com.company.jobportal.service.AuthService;
import com.company.jobportal.service.UserAccountService;
import com.company.jobportal.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService authService;
    private final UserService userService;
    private final ActivityLogService activityLogService;
    private final UserAccountService userAccountService;

    public AuthController(AuthService authService,
                          UserService userService,
                          ActivityLogService activityLogService,
                          UserAccountService userAccountService) {
        this.authService = authService;
        this.userService = userService;
        this.activityLogService = activityLogService;
        this.userAccountService = userAccountService;
    }

    @PostMapping("/register")
    public ResponseEntity<?> registerUser(@Valid @RequestBody RegisterRequest request) {
        try {
            if (request.getRole() == null || request.getRole().trim().isEmpty()) {
                request.setRole("JOB_SEEKER");
            } else {
                String normalizedRole = request.getRole().trim().toUpperCase();
                if ("ADMIN".equals(normalizedRole) || "ROLE_ADMIN".equals(normalizedRole)) {
                    return ResponseEntity.badRequest().body(Map.of("error", "Admin accounts cannot be registered publicly"));
                }
                if (!"JOB_SEEKER".equals(normalizedRole) && !"EMPLOYER".equals(normalizedRole)) {
                    return ResponseEntity.badRequest().body(Map.of("error", "Invalid role. Allowed roles are JOB_SEEKER and EMPLOYER"));
                }
                request.setRole(normalizedRole);
            }
            User registeredUser = userAccountService.registerUserWithActivity(DtoMapper.toUserEntity(request));

            return ResponseEntity.status(HttpStatus.CREATED).body(DtoMapper.toUserProfileResponse(registeredUser));
        } catch (AccessDeniedException e) {
            throw e;
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/login")
    public ResponseEntity<?> loginUser(@Valid @RequestBody LoginRequest loginRequest) {
        try {
            String token = authService.loginUser(loginRequest.getEmail(), loginRequest.getPassword());
            User user = userService.getUserByEmail(loginRequest.getEmail()).orElse(null);
            if (user != null) {
                activityLogService.logActivity(user.getEmail(), user.getRole(),
                        "USER_LOGIN", user.getName() + " logged in successfully");
            }
            UserProfileResponse userDto = user != null
                    ? DtoMapper.toUserProfileResponse(user)
                    : UserProfileResponse.builder().email(loginRequest.getEmail()).build();
            return ResponseEntity.ok(AuthLoginResponse.builder()
                    .token(token)
                    .user(userDto)
                    .build());
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
}