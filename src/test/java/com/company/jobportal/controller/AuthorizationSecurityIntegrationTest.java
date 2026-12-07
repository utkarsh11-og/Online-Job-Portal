package com.company.jobportal.controller;

import com.company.jobportal.model.Application;
import com.company.jobportal.model.JobListing;
import com.company.jobportal.model.User;
import com.company.jobportal.repository.ApplicationRepository;
import com.company.jobportal.repository.JobListingRepository;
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

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class AuthorizationSecurityIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JobListingRepository jobListingRepository;

    @Autowired
    private ApplicationRepository applicationRepository;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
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
    void realJwt_AdminAccess_And_UnauthorizedAdminBlocked() throws Exception {
        String adminToken = loginAndGetToken("admin@jobportal.com", "admin123");
        String seekerToken = loginAndGetToken("seeker@example.com", "seeker123");
        String employerToken = loginAndGetToken("employer@techcorp.com", "employer123");

        // Admin succeeds
        mockMvc.perform(get("/api/admin/stats").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/settings").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/users").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // Seeker and Employer blocked from admin, settings, and user management
        mockMvc.perform(get("/api/admin/stats").header("Authorization", "Bearer " + seekerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/settings").header("Authorization", "Bearer " + employerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/users").header("Authorization", "Bearer " + seekerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + seekerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Escalated",
                                "email", "esc@example.com",
                                "password", "pass123",
                                "role", "ADMIN"))))
                .andExpect(status().isForbidden());

        // Authenticated user can still view and update own profile
        mockMvc.perform(get("/api/users/me").header("Authorization", "Bearer " + seekerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("seeker@example.com"));
        mockMvc.perform(put("/api/users/profile")
                        .header("Authorization", "Bearer " + seekerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("headline", "Senior Java Architect"))))
                .andExpect(status().isOk());
    }

    @Test
    void realJwt_JobAuthorization_And_CrossEmployerBlocked() throws Exception {
        String adminToken = loginAndGetToken("admin@jobportal.com", "admin123");
        String employer1Token = loginAndGetToken("employer@techcorp.com", "employer123");
        String employer2Token = loginAndGetToken("hr@innovatelabs.io", "employer123");
        String seekerToken = loginAndGetToken("seeker@example.com", "seeker123");

        User employer1 = userRepository.findByEmail("employer@techcorp.com").orElseThrow();
        JobListing emp1Job = jobListingRepository.findByEmployerId(employer1.getId()).stream().findFirst().orElseThrow();

        User employer2 = userRepository.findByEmail("hr@innovatelabs.io").orElseThrow();
        JobListing pendingEmp2Job = jobListingRepository.findByEmployerId(employer2.getId()).stream()
                .filter(j -> "PENDING".equalsIgnoreCase(j.getApprovalStatus()))
                .findFirst().orElseThrow();

        // Public sees ACTIVE+APPROVED job, but not PENDING job
        mockMvc.perform(get("/api/jobs/" + emp1Job.getId()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/jobs/" + pendingEmp2Job.getId()))
                .andExpect(status().isForbidden());

        // Owning employer and ADMIN can view PENDING job
        mockMvc.perform(get("/api/jobs/" + pendingEmp2Job.getId()).header("Authorization", "Bearer " + employer2Token))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/jobs/" + pendingEmp2Job.getId()).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // Seeker cannot create jobs
        mockMvc.perform(post("/api/jobs")
                        .header("Authorization", "Bearer " + seekerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Unauthorized Job",
                                "description", "Desc",
                                "requirements", "Req",
                                "salary", 100000))))
                .andExpect(status().isForbidden());

        // Cross-employer update and delete blocked
        mockMvc.perform(put("/api/jobs/" + emp1Job.getId())
                        .header("Authorization", "Bearer " + employer2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Hijacked",
                                "description", "Desc",
                                "requirements", "Req",
                                "salary", 100000))))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/jobs/" + emp1Job.getId())
                        .header("Authorization", "Bearer " + employer2Token))
                .andExpect(status().isForbidden());

        // Owning employer can view own listings
        mockMvc.perform(get("/api/jobs/my").header("Authorization", "Bearer " + employer1Token))
                .andExpect(status().isOk());
    }

    @Test
    void realJwt_ApplicationAuthorization_And_Ownership() throws Exception {
        String adminToken = loginAndGetToken("admin@jobportal.com", "admin123");
        String employer1Token = loginAndGetToken("employer@techcorp.com", "employer123");
        String employer2Token = loginAndGetToken("hr@innovatelabs.io", "employer123");
        String seeker1Token = loginAndGetToken("seeker@example.com", "seeker123");
        String seeker2Token = loginAndGetToken("sarah@example.com", "seeker123");

        User employer1 = userRepository.findByEmail("employer@techcorp.com").orElseThrow();
        JobListing emp1Job = jobListingRepository.findByEmployerId(employer1.getId()).stream().findFirst().orElseThrow();
        User seeker1 = userRepository.findByEmail("seeker@example.com").orElseThrow();
        Application seeker1App = applicationRepository.findByJobSeekerIdOrderByAppliedAtDesc(seeker1.getId())
                .stream().findFirst().orElseThrow();

        // Employer cannot submit job applications
        mockMvc.perform(post("/api/applications")
                        .header("Authorization", "Bearer " + employer1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("jobListingId", emp1Job.getId()))))
                .andExpect(status().isForbidden());

        // Non-owning employer and seeker cannot view job applications list
        mockMvc.perform(get("/api/applications/job/" + emp1Job.getId())
                        .header("Authorization", "Bearer " + employer2Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/applications/job/" + emp1Job.getId())
                        .header("Authorization", "Bearer " + seeker1Token))
                .andExpect(status().isForbidden());

        // Owning employer and admin can view job applications list
        mockMvc.perform(get("/api/applications/job/" + emp1Job.getId())
                        .header("Authorization", "Bearer " + employer1Token))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/applications/job/" + emp1Job.getId())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // Other seeker and unrelated employer cannot view seeker1's application
        mockMvc.perform(get("/api/applications/" + seeker1App.getId())
                        .header("Authorization", "Bearer " + seeker2Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/applications/" + seeker1App.getId())
                        .header("Authorization", "Bearer " + employer2Token))
                .andExpect(status().isForbidden());

        // Owning seeker and owning employer can view seeker1's application
        mockMvc.perform(get("/api/applications/" + seeker1App.getId())
                        .header("Authorization", "Bearer " + seeker1Token))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/applications/" + seeker1App.getId())
                        .header("Authorization", "Bearer " + employer1Token))
                .andExpect(status().isOk());

        // Seeker and non-owning employer cannot change application status
        mockMvc.perform(put("/api/applications/" + seeker1App.getId() + "/status")
                        .header("Authorization", "Bearer " + seeker1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "ACCEPTED"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/applications/" + seeker1App.getId() + "/status")
                        .header("Authorization", "Bearer " + employer2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "ACCEPTED"))))
                .andExpect(status().isForbidden());

        // Owning employer can change status
        mockMvc.perform(put("/api/applications/" + seeker1App.getId() + "/status")
                        .header("Authorization", "Bearer " + employer1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "SHORTLISTED"))))
                .andExpect(status().isOk());

        // Other seeker and employer cannot delete seeker1's application
        mockMvc.perform(delete("/api/applications/" + seeker1App.getId())
                        .header("Authorization", "Bearer " + seeker2Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/applications/" + seeker1App.getId())
                        .header("Authorization", "Bearer " + employer1Token))
                .andExpect(status().isForbidden());
    }
}
