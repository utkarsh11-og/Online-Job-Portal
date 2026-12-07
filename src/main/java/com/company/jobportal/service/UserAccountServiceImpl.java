package com.company.jobportal.service;

import com.company.jobportal.dto.ProfileUpdateRequest;
import com.company.jobportal.exception.ConflictException;
import com.company.jobportal.exception.ResourceNotFoundException;
import com.company.jobportal.model.JobListing;
import com.company.jobportal.model.UploadedFile;
import com.company.jobportal.model.User;
import com.company.jobportal.repository.ApplicationRepository;
import com.company.jobportal.repository.JobListingRepository;
import com.company.jobportal.repository.MessageRepository;
import com.company.jobportal.repository.UploadedFileRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Transactional coordinator ensuring user mutations and activity logs commit or roll back together.
 */
@Service
public class UserAccountServiceImpl implements UserAccountService {

    private final UserService userService;
    private final AuthService authService;
    private final ActivityLogService activityLogService;
    private final ApplicationRepository applicationRepository;
    private final JobListingRepository jobListingRepository;
    private final MessageRepository messageRepository;
    private final MessageService messageService;
    private final UploadedFileRepository uploadedFileRepository;
    private final FileUploadService fileUploadService;
    private final SystemSettingService systemSettingService;

    public UserAccountServiceImpl(UserService userService,
                                  AuthService authService,
                                  ActivityLogService activityLogService,
                                  ApplicationRepository applicationRepository,
                                  JobListingRepository jobListingRepository,
                                  MessageRepository messageRepository,
                                  MessageService messageService,
                                  UploadedFileRepository uploadedFileRepository,
                                  FileUploadService fileUploadService,
                                  SystemSettingService systemSettingService) {
        this.userService = userService;
        this.authService = authService;
        this.activityLogService = activityLogService;
        this.applicationRepository = applicationRepository;
        this.jobListingRepository = jobListingRepository;
        this.messageRepository = messageRepository;
        this.messageService = messageService;
        this.uploadedFileRepository = uploadedFileRepository;
        this.fileUploadService = fileUploadService;
        this.systemSettingService = systemSettingService;
    }

    @Override
    @Transactional
    public User registerUserWithActivity(User user) {
        String allowRegistration = systemSettingService.getSettingValue("ALLOW_REGISTRATION", "true");
        if (!"true".equalsIgnoreCase(allowRegistration != null ? allowRegistration.trim() : "")) {
            throw new AccessDeniedException("Public registration is currently disabled by administrator settings");
        }
        User registeredUser = authService.registerUser(user);
        activityLogService.logActivity(
                registeredUser.getEmail(),
                registeredUser.getRole(),
                "USER_REGISTERED",
                "Registered new " + registeredUser.getRole() + " account: " + registeredUser.getName()
        );
        return registeredUser;
    }

    @Override
    @Transactional
    public User createUserByAdmin(User user, String actorEmail) {
        User created = userService.createUser(user);
        activityLogService.logActivity(
                actorEmail,
                "ADMIN",
                "USER_CREATED",
                "Created user account " + created.getEmail() + " (" + created.getRole() + ")"
        );
        return created;
    }

    @Override
    @Transactional
    public Optional<User> updateUserByAdmin(Long id, User userDetails, String actorEmail) {
        return userService.getUserById(id).map(user -> {
            if (userDetails.getName() != null && !userDetails.getName().trim().isEmpty()) {
                user.setName(userDetails.getName().trim());
            }
            if (userDetails.getEmail() != null && !userDetails.getEmail().trim().isEmpty()) {
                user.setEmail(userDetails.getEmail().trim());
            }
            if (userDetails.getRole() != null && !userDetails.getRole().trim().isEmpty()) {
                user.setRole(userDetails.getRole().trim().toUpperCase());
            }
            if (userDetails.getHeadline() != null) {
                user.setHeadline(userDetails.getHeadline().trim());
            }
            if (userDetails.getPhone() != null) {
                user.setPhone(userDetails.getPhone().trim());
            }
            if (userDetails.getSkills() != null) {
                user.setSkills(userDetails.getSkills().trim());
            }
            String rawNewPassword = (userDetails.getPassword() != null && !userDetails.getPassword().isBlank())
                    ? userDetails.getPassword()
                    : null;
            User updated = userService.updateUser(user, rawNewPassword);
            activityLogService.logActivity(
                    actorEmail,
                    "ADMIN",
                    "USER_UPDATED",
                    "Updated user account " + updated.getEmail() + " (" + updated.getRole() + ")"
            );
            return updated;
        });
    }

    @Override
    @Transactional
    public void deleteUserByAdmin(Long id, String actorEmail) {
        User user = userService.getUserById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with ID: " + id));

        if (applicationRepository.countByJobSeekerId(id) > 0) {
            throw new ConflictException("Cannot delete user who has submitted job applications");
        }
        if (messageRepository.countBySenderIdOrReceiverId(id, id) > 0) {
            throw new ConflictException("Cannot delete user who has sent or received messages");
        }
        if (applicationRepository.countByJobListingEmployerId(id) > 0) {
            throw new ConflictException("Cannot delete employer who owns job listings with applications");
        }

        List<JobListing> ownedJobs = jobListingRepository.findByEmployerId(id);
        for (JobListing job : ownedJobs) {
            messageService.detachJobListing(job.getId());
            jobListingRepository.deleteById(job.getId());
        }
        if (!ownedJobs.isEmpty()) {
            jobListingRepository.flush();
        }

        List<UploadedFile> ownedFiles = uploadedFileRepository.findByOwnerId(id);
        for (UploadedFile file : ownedFiles) {
            boolean deleted = fileUploadService.deleteMetadataIfUnreferenced(file, id);
            if (!deleted) {
                throw new ConflictException("Cannot delete user because uploaded resume file is referenced by retained records");
            }
        }
        if (!ownedFiles.isEmpty()) {
            uploadedFileRepository.flush();
        }

        userService.deleteUser(id);
        activityLogService.logActivity(
                actorEmail,
                "ADMIN",
                "USER_DELETED",
                "Deleted user account " + user.getEmail()
        );
    }

    @Override
    @Transactional
    public User updateProfileWithActivity(User user, ProfileUpdateRequest request) {
        if (request.getName() != null && !request.getName().trim().isEmpty()) {
            user.setName(request.getName().trim());
        }
        if (request.getHeadline() != null) {
            user.setHeadline(request.getHeadline().trim());
        }
        if (request.getSkills() != null) {
            user.setSkills(request.getSkills().trim());
        }
        if (request.getResumeUrl() != null) {
            user.setResumeUrl(request.getResumeUrl().trim());
        }
        if (request.getPhone() != null) {
            user.setPhone(request.getPhone().trim());
        }
        User updated = userService.updateUser(user);
        activityLogService.logActivity(
                updated.getEmail(),
                updated.getRole(),
                "PROFILE_UPDATED",
                "Updated profile details and skills"
        );
        return updated;
    }

    @Override
    @Transactional
    public void changePasswordWithActivity(User user, String currentPassword, String newPassword) {
        userService.changePassword(user, currentPassword, newPassword);
        activityLogService.logActivity(
                user.getEmail(),
                user.getRole(),
                "PASSWORD_CHANGED",
                "Updated account password"
        );
    }
}
