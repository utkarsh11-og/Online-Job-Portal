package com.company.jobportal.service;

import com.company.jobportal.model.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.userdetails.UserDetailsService;

import java.util.List;
import java.util.Optional;

public interface UserService extends UserDetailsService {
    User createUser(User user);
    Optional<User> getUserById(Long id);
    Optional<User> getUserByEmail(String email);
    List<User> getAllUsers();
    Page<User> getAllUsers(Pageable pageable);
    User updateUser(User user);
    User updateUser(User user, String rawNewPassword);
    void changePassword(User user, String currentPassword, String newPassword);
    void deleteUser(Long id);
}