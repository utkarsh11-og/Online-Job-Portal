package com.company.jobportal.service;

import com.company.jobportal.dto.ProfileUpdateRequest;
import com.company.jobportal.model.User;

import java.util.Optional;

/**
 * Coordinates atomic user lifecycle operations together with their activity log records.
 */
public interface UserAccountService {
    User registerUserWithActivity(User user);

    User createUserByAdmin(User user, String actorEmail);

    Optional<User> updateUserByAdmin(Long id, User userDetails, String actorEmail);

    void deleteUserByAdmin(Long id, String actorEmail);

    User updateProfileWithActivity(User user, ProfileUpdateRequest request);

    void changePasswordWithActivity(User user, String currentPassword, String newPassword);
}
