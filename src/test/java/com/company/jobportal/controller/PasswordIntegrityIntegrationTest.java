package com.company.jobportal.controller;

import com.company.jobportal.model.User;
import com.company.jobportal.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class PasswordIntegrityIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private UserRepository userRepository;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    private String registerUser(String name, String email, String password, String role) throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", name,
                                "email", email,
                                "password", password,
                                "role", role))))
                .andExpect(status().isCreated());
        return loginAndGetToken(email, password);
    }

    private String loginAndGetToken(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return json.get("token").asText();
    }

    @Test
    void profileUpdate_PreservesPasswordHashAndExistingLogin() throws Exception {
        String email = "profile_" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        String token = registerUser("Profile User", email, "initialPass123", "JOB_SEEKER");
        String hashBefore = userRepository.findByEmail(email).orElseThrow().getPassword();

        mockMvc.perform(put("/api/users/profile")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Updated Profile User",
                                "headline", "Backend Developer",
                                "skills", "Java, Spring Boot"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Updated Profile User"));

        String hashAfter = userRepository.findByEmail(email).orElseThrow().getPassword();
        assertEquals(hashBefore, hashAfter);

        // Existing password must still log in
        loginAndGetToken(email, "initialPass123");
    }

    @Test
    void adminUpdate_WithoutPassword_PreservesHashAndExistingLogin() throws Exception {
        String email = "admedit_" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        registerUser("Target User", email, "keepMe123", "JOB_SEEKER");
        User target = userRepository.findByEmail(email).orElseThrow();
        String hashBefore = target.getPassword();
        String adminToken = loginAndGetToken("admin@jobportal.com", "admin123");

        mockMvc.perform(put("/api/admin/users/" + target.getId())
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Target User Renamed",
                                "headline", "Updated by Admin"))))
                .andExpect(status().isOk());

        String hashAfter = userRepository.findByEmail(email).orElseThrow().getPassword();
        assertEquals(hashBefore, hashAfter);

        loginAndGetToken(email, "keepMe123");
    }

    @Test
    void adminUpdate_WithNewPassword_AllowsNewLoginAndRejectsOldLogin() throws Exception {
        String email = "admreset_" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        registerUser("Reset User", email, "oldPass123", "EMPLOYER");
        User target = userRepository.findByEmail(email).orElseThrow();
        String adminToken = loginAndGetToken("admin@jobportal.com", "admin123");

        mockMvc.perform(put("/api/admin/users/" + target.getId())
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Reset User",
                                "password", "brandNewPass456"))))
                .andExpect(status().isOk());

        // Old password must be rejected
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", "oldPass123"))))
                .andExpect(status().isBadRequest());

        // New password must succeed
        loginAndGetToken(email, "brandNewPass456");
    }

    @Test
    void changePassword_SucceedsWithCorrectCurrentPassword() throws Exception {
        String email = "changepw_" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        String token = registerUser("Change PW User", email, "currentPass123", "JOB_SEEKER");

        mockMvc.perform(put("/api/users/password")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "currentPassword", "currentPass123",
                                "newPassword", "updatedPass789"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Password updated successfully"));

        // Old password rejected, new password succeeds
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", "currentPass123"))))
                .andExpect(status().isBadRequest());

        loginAndGetToken(email, "updatedPass789");
    }

    @Test
    void changePassword_IncorrectCurrentPassword_LeavesHashUnchanged() throws Exception {
        String email = "wrongpw_" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        String token = registerUser("Wrong PW User", email, "realPass123", "JOB_SEEKER");
        String hashBefore = userRepository.findByEmail(email).orElseThrow().getPassword();

        mockMvc.perform(put("/api/users/password")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "currentPassword", "wrongGuess",
                                "newPassword", "attackerPass999"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Current password is incorrect"));

        String hashAfter = userRepository.findByEmail(email).orElseThrow().getPassword();
        assertEquals(hashBefore, hashAfter);

        loginAndGetToken(email, "realPass123");
    }

    @Test
    void changePassword_Unauthenticated_IsRejected() throws Exception {
        mockMvc.perform(put("/api/users/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "currentPassword", "any",
                                "newPassword", "anyNew"))))
                .andExpect(status().isForbidden());
    }
}
