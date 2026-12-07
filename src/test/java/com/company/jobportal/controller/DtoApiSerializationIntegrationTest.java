package com.company.jobportal.controller;

import com.company.jobportal.model.JobListing;
import com.company.jobportal.model.UploadedFile;
import com.company.jobportal.model.User;
import com.company.jobportal.repository.ActivityLogRepository;
import com.company.jobportal.repository.ApplicationRepository;
import com.company.jobportal.repository.JobListingRepository;
import com.company.jobportal.repository.MessageRepository;
import com.company.jobportal.repository.UploadedFileRepository;
import com.company.jobportal.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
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
class DtoApiSerializationIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JobListingRepository jobListingRepository;

    @Autowired
    private ApplicationRepository applicationRepository;

    @Autowired
    private MessageRepository messageRepository;

    @Autowired
    private UploadedFileRepository uploadedFileRepository;

    @Autowired
    private ActivityLogRepository activityLogRepository;

    @Autowired
    private BCryptPasswordEncoder passwordEncoder;

    private User admin;
    private User employer;
    private User seeker;
    private User otherSeeker;
    private JobListing job;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        String suffix = UUID.randomUUID().toString().substring(0, 8);
        admin = saveUser("Admin", "admin.dto." + suffix + "@test.com", "ADMIN");
        employer = saveUser("Employer Co", "emp.dto." + suffix + "@test.com", "EMPLOYER");
        seeker = saveUser("Seeker One", "seeker.dto." + suffix + "@test.com", "JOB_SEEKER");
        otherSeeker = saveUser("Seeker Two", "other.dto." + suffix + "@test.com", "JOB_SEEKER");

        job = new JobListing();
        job.setTitle("Java Platform Engineer");
        job.setDescription("Build DTO layer");
        job.setRequirements("Java, Spring Boot");
        job.setSalary(160000.0);
        job.setCompanyName("Employer Co");
        job.setLocation("Remote");
        job.setJobType("Full-time");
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
        u.setHeadline("Headline");
        u.setPhone("9999999999");
        u.setSkills("Java");
        return userRepository.save(u);
    }

    @Test
    void authAndUserEndpoints_NeverSerializePasswordHash() throws Exception {
        String email = "new.dto." + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
        MvcResult regRes = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"New User\",\"email\":\"" + email + "\",\"password\":\"Secret123!\",\"role\":\"JOB_SEEKER\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andReturn();
        assertFalse(regRes.getResponse().getContentAsString().contains("password"),
                "Register response must not expose password");

        MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Secret123!\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.user.email").value(email))
                .andReturn();
        assertFalse(loginRes.getResponse().getContentAsString().contains("password"),
                "Login response must not expose password");

        MvcResult meRes = mockMvc.perform(get("/api/users/me")
                        .with(user(seeker.getEmail()).roles("JOB_SEEKER")))
                .andExpect(status().isOk())
                .andReturn();
        assertFalse(meRes.getResponse().getContentAsString().contains("password"));

        MvcResult adminUsersRes = mockMvc.perform(get("/api/admin/users")
                        .with(user(admin.getEmail()).roles("ADMIN")))
                .andExpect(status().isOk())
                .andReturn();
        assertFalse(adminUsersRes.getResponse().getContentAsString().contains("password"));
    }

    @Test
    void jobApplicationMessagingAndFileEndpoints_ReturnExpectedDtosAndEnforceOwnership() throws Exception {
        // Upload resume DTO must not expose server filesystem paths
        byte[] pdfBytes = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF".getBytes();
        MockMultipartFile file = new MockMultipartFile("file", "cv.pdf", "application/pdf", pdfBytes);
        MvcResult uploadRes = mockMvc.perform(multipart("/api/files/upload")
                        .file(file)
                        .with(user(seeker.getEmail()).roles("JOB_SEEKER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fileName").isNotEmpty())
                .andExpect(jsonPath("$.originalFileName").value("cv.pdf"))
                .andExpect(jsonPath("$.fileUrl").isNotEmpty())
                .andReturn();
        String uploadJson = uploadRes.getResponse().getContentAsString();
        assertFalse(uploadJson.contains("uploads"), "Upload response must not leak server filesystem paths");
        String fileUrl = objectMapper.readTree(uploadJson).get("fileUrl").asText();

        // Apply via DTO
        MvcResult applyRes = mockMvc.perform(post("/api/applications")
                        .with(user(seeker.getEmail()).roles("JOB_SEEKER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jobListingId\":" + job.getId() + ",\"coverLetter\":\"Ready\",\"resumeUrl\":\"" + fileUrl + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.jobSeeker.name").value("Seeker One"))
                .andExpect(jsonPath("$.jobListing.employer.name").value("Employer Co"))
                .andReturn();
        String applyJson = applyRes.getResponse().getContentAsString();
        assertFalse(applyJson.contains("password"));
        long appId = objectMapper.readTree(applyJson).get("id").asLong();

        // Ownership check preserved on GET /api/applications/{id}
        mockMvc.perform(get("/api/applications/" + appId)
                        .with(user(otherSeeker.getEmail()).roles("JOB_SEEKER")))
                .andExpect(status().isForbidden());

        // Messaging + contacts DTOs must not expose password, email, or phone
        MvcResult msgRes = mockMvc.perform(post("/api/messages")
                        .with(user(seeker.getEmail()).roles("JOB_SEEKER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receiverId\":" + employer.getId() + ",\"jobListingId\":" + job.getId() + ",\"content\":\"Hello\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content").value("Hello"))
                .andExpect(jsonPath("$.sender.name").value("Seeker One"))
                .andExpect(jsonPath("$.jobListing.title").value("Java Platform Engineer"))
                .andReturn();
        assertFalse(msgRes.getResponse().getContentAsString().contains("password"));

        MvcResult contactsRes = mockMvc.perform(get("/api/messages/contacts")
                        .with(user(seeker.getEmail()).roles("JOB_SEEKER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Employer Co"))
                .andReturn();
        JsonNode contactNode = objectMapper.readTree(contactsRes.getResponse().getContentAsString()).get(0);
        assertFalse(contactNode.has("password"));
        assertFalse(contactNode.has("email"));
        assertFalse(contactNode.has("phone"));

        // Admin settings & activities DTOs + non-ADMIN rejection
        mockMvc.perform(get("/api/settings").with(user(seeker.getEmail()).roles("JOB_SEEKER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/settings").with(user(admin.getEmail()).roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].settingKey").isNotEmpty());
        mockMvc.perform(get("/api/admin/activities").with(user(admin.getEmail()).roles("ADMIN")))
                .andExpect(status().isOk());
    }
}
