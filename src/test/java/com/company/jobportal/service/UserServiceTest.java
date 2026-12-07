package com.company.jobportal.service;

import com.company.jobportal.model.User;
import com.company.jobportal.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private BCryptPasswordEncoder passwordEncoder;

    @InjectMocks
    private UserServiceImpl userService;

    private User sampleUser;

    @BeforeEach
    void setUp() {
        sampleUser = new User();
        sampleUser.setId(1L);
        sampleUser.setName("Jane Doe");
        sampleUser.setEmail("jane@example.com");
        sampleUser.setPassword("plainPass123");
        sampleUser.setRole("JOB_SEEKER");
        sampleUser.setSkills("Java, Spring Boot");
    }

    @Test
    void createUser_EncodesPasswordAndSaves() {
        when(passwordEncoder.encode("plainPass123")).thenReturn("encodedPass");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        User created = userService.createUser(sampleUser);

        assertNotNull(created);
        assertEquals("encodedPass", created.getPassword());
        verify(passwordEncoder, times(1)).encode("plainPass123");
        verify(userRepository, times(1)).save(sampleUser);
    }

    @Test
    void getUserById_Found() {
        when(userRepository.findById(1L)).thenReturn(Optional.of(sampleUser));

        Optional<User> result = userService.getUserById(1L);

        assertTrue(result.isPresent());
        assertEquals("Jane Doe", result.get().getName());
    }

    @Test
    void getUserById_NotFound() {
        when(userRepository.findById(99L)).thenReturn(Optional.empty());

        Optional<User> result = userService.getUserById(99L);

        assertFalse(result.isPresent());
    }

    @Test
    void getUserByEmail_Found() {
        when(userRepository.findByEmail("jane@example.com")).thenReturn(Optional.of(sampleUser));

        Optional<User> result = userService.getUserByEmail("jane@example.com");

        assertTrue(result.isPresent());
        assertEquals(1L, result.get().getId());
    }

    @Test
    void getAllUsers_ReturnsList() {
        User user2 = new User();
        user2.setId(2L);
        user2.setName("Bob Smith");

        when(userRepository.findAll()).thenReturn(Arrays.asList(sampleUser, user2));

        List<User> list = userService.getAllUsers();

        assertEquals(2, list.size());
        verify(userRepository, times(1)).findAll();
    }

    @Test
    void createUser_NullOrBlankPassword_ThrowsException() {
        sampleUser.setPassword(null);
        assertThrows(IllegalArgumentException.class, () -> userService.createUser(sampleUser));

        sampleUser.setPassword("   ");
        assertThrows(IllegalArgumentException.class, () -> userService.createUser(sampleUser));

        verify(passwordEncoder, never()).encode(any());
        verify(userRepository, never()).save(any());
    }

    @Test
    void updateUser_PreservesExistingPasswordHashWithoutReEncoding() {
        sampleUser.setPassword("$2a$10$existingEncodedHashValue123456789012345678901234567890");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        User updated = userService.updateUser(sampleUser);

        assertEquals("$2a$10$existingEncodedHashValue123456789012345678901234567890", updated.getPassword());
        verify(passwordEncoder, never()).encode(any());
        verify(userRepository, times(1)).save(sampleUser);
    }

    @Test
    void updateUserWithRawPassword_EncodesPasswordOnceWhenProvided() {
        sampleUser.setPassword("existingHash");
        when(passwordEncoder.encode("newPass456")).thenReturn("encodedNewPass");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        User updated = userService.updateUser(sampleUser, "newPass456");

        assertEquals("encodedNewPass", updated.getPassword());
        verify(passwordEncoder, times(1)).encode("newPass456");
        verify(userRepository, times(1)).save(sampleUser);
    }

    @Test
    void updateUserWithRawPassword_BlankOrNullPreservesExistingHash() {
        sampleUser.setPassword("existingHash");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        User updatedNull = userService.updateUser(sampleUser, null);
        User updatedBlank = userService.updateUser(sampleUser, "   ");

        assertEquals("existingHash", updatedNull.getPassword());
        assertEquals("existingHash", updatedBlank.getPassword());
        verify(passwordEncoder, never()).encode(any());
    }

    @Test
    void changePassword_ValidCurrentPassword_EncodesNewPasswordOnce() {
        sampleUser.setPassword("existingHash");
        when(passwordEncoder.matches("oldPass", "existingHash")).thenReturn(true);
        when(passwordEncoder.encode("newSecurePass")).thenReturn("newEncodedHash");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        userService.changePassword(sampleUser, "oldPass", "newSecurePass");

        assertEquals("newEncodedHash", sampleUser.getPassword());
        verify(passwordEncoder, times(1)).encode("newSecurePass");
        verify(userRepository, times(1)).save(sampleUser);
    }

    @Test
    void changePassword_IncorrectCurrentPassword_ThrowsAndLeavesHashUnchanged() {
        sampleUser.setPassword("existingHash");
        when(passwordEncoder.matches("wrongPass", "existingHash")).thenReturn(false);

        assertThrows(IllegalArgumentException.class,
                () -> userService.changePassword(sampleUser, "wrongPass", "newSecurePass"));

        assertEquals("existingHash", sampleUser.getPassword());
        verify(passwordEncoder, never()).encode(any());
        verify(userRepository, never()).save(any());
    }

    @Test
    void changePassword_BlankPasswords_ThrowsException() {
        sampleUser.setPassword("existingHash");

        assertThrows(IllegalArgumentException.class,
                () -> userService.changePassword(sampleUser, "  ", "newPass"));
        assertThrows(IllegalArgumentException.class,
                () -> userService.changePassword(sampleUser, "oldPass", "  "));

        verify(passwordEncoder, never()).encode(any());
        verify(userRepository, never()).save(any());
    }

    @Test
    void deleteUser_CallsRepositoryDelete() {
        doNothing().when(userRepository).deleteById(1L);

        userService.deleteUser(1L);

        verify(userRepository, times(1)).deleteById(1L);
    }
}
