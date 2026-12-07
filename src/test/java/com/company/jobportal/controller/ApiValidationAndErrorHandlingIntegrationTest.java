package com.company.jobportal.controller;

import com.company.jobportal.model.JobListing;
import com.company.jobportal.model.UploadedFile;
import com.company.jobportal.model.User;
import com.company.jobportal.repository.JobListingRepository;
import com.company.jobportal.repository.UploadedFileRepository;
import com.company.jobportal.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class ApiValidationAndErrorHandlingIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JobListingRepository jobListingRepository;

    @Autowired
    private UploadedFileRepository uploadedFileRepository;

    @Autowired
    private BCryptPasswordEncoder passwordEncoder;

    private MockMvc mockMvc;
    private User admin;
    private User employer;
    private User seeker;
    private JobListing job;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        admin = saveUser("Admin", "admin.val." + suffix + "@test.com", "ADMIN");
        employer = saveUser("Employer", "emp.val." + suffix + "@test.com", "EMPLOYER");
        seeker = saveUser("Seeker", "seeker.val." + suffix + "@test.com", "JOB_SEEKER");

        UploadedFile resume = new UploadedFile();
        resume.setStoredFileName("val-" + suffix + ".pdf");
        resume.setOriginalFileName("resume.pdf");
        resume.setContentType("application/pdf");
        resume.setFileSize(1024L);
        resume.setOwner(seeker);
        uploadedFileRepository.save(resume);

        seeker.setResumeUrl("/api/files/" + resume.getStoredFileName());
        seeker = userRepository.save(seeker);

        job = new JobListing();
        job.setTitle("Validation Engineer");
        job.setDescription("Validate inputs");
        job.setRequirements("Java");
        job.setSalary(130000.0);
        job.setCompanyName("Employer");
        job.setEmployer(employer);
        job.setStatus("ACTIVE");
        job.setApprovalStatus("APPROVED");
        job = jobListingRepository.save(job);
    }

    private User saveUser(String name, String email, String role) {
        User u = new User();
        u.setName(name);
        u.setEmail(email);
        u.setPassword(passwordEncoder.encode("Pass1234!"));
        u.setRole(role);
        return userRepository.save(u);
    }

    @Test
    void validationErrors_ReturnStandardizedApiErrorWithoutStackTraces() throws Exception {
        // Invalid email and short password on registration
        MvcResult badReg = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"email\":\"not-an-email\",\"password\":\"123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.error").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors.name").exists())
                .andExpect(jsonPath("$.fieldErrors.email").exists())
                .andExpect(jsonPath("$.fieldErrors.password").exists())
                .andReturn();
        assertFalse(badReg.getResponse().getContentAsString().contains("Exception"));

        // Invalid job request (missing title + negative salary)
        mockMvc.perform(post("/api/jobs")
                        .with(user(employer.getEmail()).roles("EMPLOYER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"\",\"description\":\"Desc\",\"requirements\":\"Req\",\"salary\":-100}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.title").exists())
                .andExpect(jsonPath("$.fieldErrors.salary").exists());

        // Invalid application request (missing jobListingId)
        mockMvc.perform(post("/api/applications")
                        .with(user(seeker.getEmail()).roles("JOB_SEEKER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"coverLetter\":\"Hi\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.jobListingId").exists());

        // Invalid message request (blank content)
        mockMvc.perform(post("/api/messages")
                        .with(user(seeker.getEmail()).roles("JOB_SEEKER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receiverId\":" + employer.getId() + ",\"content\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.content").exists());

        // Malformed JSON payload
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{bad json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
                .andExpect(jsonPath("$.error").isNotEmpty());
    }

    @Test
    void systemSettingsValidationAndAllowRegistrationEnforcement() throws Exception {
        // Invalid setting values must be rejected with 400
        mockMvc.perform(put("/api/settings/MAX_APPLICATIONS_PER_DAY")
                        .with(user(admin.getEmail()).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\"not-a-number\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").isNotEmpty());

        mockMvc.perform(put("/api/settings/AUTO_APPROVE_JOBS")
                        .with(user(admin.getEmail()).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\"maybe\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").isNotEmpty());

        mockMvc.perform(put("/api/settings/ADMIN_EMAIL")
                        .with(user(admin.getEmail()).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\"invalid-email\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Disable public registration and verify /api/auth/register is blocked (403) while admin creation still works
        try {
            mockMvc.perform(put("/api/settings/ALLOW_REGISTRATION")
                            .with(user(admin.getEmail()).roles("ADMIN"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"value\":\"false\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.settingValue").value("false"));

            String blockedEmail = "blocked." + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
            mockMvc.perform(post("/api/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"Blocked\",\"email\":\"" + blockedEmail + "\",\"password\":\"Pass1234!\",\"role\":\"JOB_SEEKER\"}"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                    .andExpect(jsonPath("$.error").isNotEmpty());

            String adminCreatedEmail = "created." + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
            mockMvc.perform(post("/api/admin/users")
                            .with(user(admin.getEmail()).roles("ADMIN"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"AdminCreated\",\"email\":\"" + adminCreatedEmail + "\",\"password\":\"Pass1234!\",\"role\":\"JOB_SEEKER\"}"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.user.email").value(adminCreatedEmail));
        } finally {
            mockMvc.perform(put("/api/settings/ALLOW_REGISTRATION")
                            .with(user(admin.getEmail()).roles("ADMIN"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"value\":\"true\"}"))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void authNotFoundAndDuplicateConflictResponses_AreConsistent() throws Exception {
        // Unauthorized
        mockMvc.perform(get("/api/users/me"))
                .andExpect(status().isForbidden());

        // Forbidden
        mockMvc.perform(get("/api/settings").with(user(seeker.getEmail()).roles("JOB_SEEKER")))
                .andExpect(status().isForbidden());

        // Duplicate application -> 409 Conflict
        mockMvc.perform(post("/api/applications")
                        .with(user(seeker.getEmail()).roles("JOB_SEEKER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jobListingId\":" + job.getId() + ",\"coverLetter\":\"First\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/applications")
                        .with(user(seeker.getEmail()).roles("JOB_SEEKER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jobListingId\":" + job.getId() + ",\"coverLetter\":\"Duplicate\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Missing job -> 404 Not Found
        mockMvc.perform(post("/api/applications")
                        .with(user(seeker.getEmail()).roles("JOB_SEEKER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jobListingId\":999999,\"coverLetter\":\"Missing\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").isNotEmpty());
    }

    @Test
    void missingStaticResource_Returns404WithoutStackTrace() throws Exception {
        MvcResult result = mockMvc.perform(get("/favicon.ico"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.error").value("The requested resource was not found"))
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertFalse(body.contains("Exception"), "Error body must not expose exception details");
    }
}
