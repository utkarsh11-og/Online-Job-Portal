package com.company.jobportal.controller;

import com.company.jobportal.model.JobListing;
import com.company.jobportal.model.Message;
import com.company.jobportal.model.User;
import com.company.jobportal.repository.JobListingRepository;
import com.company.jobportal.repository.MessageRepository;
import com.company.jobportal.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class RecommendationsAndMessagingIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JobListingRepository jobListingRepository;

    @Autowired
    private MessageRepository messageRepository;

    @Autowired
    private BCryptPasswordEncoder passwordEncoder;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private User employer;
    private User seeker;
    private User thirdPartySeeker;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        String suffix = UUID.randomUUID().toString().substring(0, 8);
        employer = createUser("Rec Emp " + suffix, "rec.emp." + suffix + "@test.com", "EMPLOYER", null, null);
        seeker = createUser("Rec Seeker " + suffix, "rec.seeker." + suffix + "@test.com", "JOB_SEEKER",
                "Rust GraphQL Specialist", "Rust, GraphQL, Kubernetes");
        thirdPartySeeker = createUser("Third Seeker " + suffix, "third.seeker." + suffix + "@test.com", "JOB_SEEKER",
                "Frontend Engineer", "React");
    }

    private User createUser(String name, String email, String role, String headline, String skills) {
        User u = new User();
        u.setName(name);
        u.setEmail(email);
        u.setPassword(passwordEncoder.encode("secret123"));
        u.setRole(role);
        u.setHeadline(headline);
        u.setSkills(skills);
        return userRepository.save(u);
    }

    private JobListing createJob(String title, String requirements, String status, String approvalStatus) {
        JobListing job = new JobListing();
        job.setTitle(title);
        job.setCompanyName("Phase4 Co");
        job.setDescription("Phase 4 verification role: " + title);
        job.setRequirements(requirements);
        job.setSalary(1200000.0);
        job.setLocation("Remote");
        job.setJobType("Full-time");
        job.setEmployer(employer);
        job.setStatus(status);
        job.setApprovalStatus(approvalStatus);
        return jobListingRepository.save(job);
    }

    @Test
    void recommendations_RanksSkillMatchesFirst_AndFiltersActiveApprovedOnly() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 6);
        JobListing bestMatch = createJob("Rust Platform Engineer " + tag, "Rust, GraphQL, Kubernetes", "ACTIVE", "APPROVED");
        JobListing partialMatch = createJob("DevOps Engineer " + tag, "Kubernetes, Docker", "ACTIVE", "APPROVED");
        JobListing pendingJob = createJob("Pending Rust Job " + tag, "Rust, GraphQL", "ACTIVE", "PENDING");
        JobListing rejectedJob = createJob("Rejected Rust Job " + tag, "Rust, GraphQL", "ACTIVE", "REJECTED");
        JobListing closedJob = createJob("Closed Rust Job " + tag, "Rust, GraphQL", "CLOSED", "APPROVED");

        MvcResult result = mockMvc.perform(get("/api/jobs/recommendations")
                        .with(user(seeker.getEmail()).roles("JOB_SEEKER")))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode array = objectMapper.readTree(result.getResponse().getContentAsString());
        assertTrue(array.isArray());

        List<Long> returnedIds = new ArrayList<>();
        for (JsonNode item : array) {
            returnedIds.add(item.get("id").asLong());
        }

        assertTrue(returnedIds.contains(bestMatch.getId()), "Best skill match should appear in recommendations");
        assertTrue(returnedIds.indexOf(bestMatch.getId()) >= 0);
        if (returnedIds.contains(partialMatch.getId())) {
            assertTrue(returnedIds.indexOf(bestMatch.getId()) < returnedIds.indexOf(partialMatch.getId()),
                    "Higher skill match should rank before lower skill match");
        }
        assertFalse(returnedIds.contains(pendingJob.getId()), "PENDING jobs must not appear in recommendations");
        assertFalse(returnedIds.contains(rejectedJob.getId()), "REJECTED jobs must not appear in recommendations");
        assertFalse(returnedIds.contains(closedJob.getId()), "CLOSED jobs must not appear in recommendations");

        mockMvc.perform(get("/api/jobs/recommendations")
                        .with(user(employer.getEmail()).roles("EMPLOYER")))
                .andExpect(status().isForbidden());
    }

    @Test
    void messages_ThirdPartyCannotReadPrivateConversation() throws Exception {
        String secretContent = "Confidential offer details " + UUID.randomUUID();
        Message privateMsg = new Message();
        privateMsg.setSender(employer);
        privateMsg.setReceiver(seeker);
        privateMsg.setContent(secretContent);
        messageRepository.save(privateMsg);

        // Authorized participants can see the message
        MvcResult seekerResult = mockMvc.perform(get("/api/messages/conversation/" + employer.getId())
                        .with(user(seeker.getEmail()).roles("JOB_SEEKER")))
                .andExpect(status().isOk())
                .andReturn();
        assertTrue(seekerResult.getResponse().getContentAsString().contains(secretContent));

        // Third party querying conversation with either participant never sees A <-> B messages
        MvcResult thirdVsEmployer = mockMvc.perform(get("/api/messages/conversation/" + employer.getId())
                        .with(user(thirdPartySeeker.getEmail()).roles("JOB_SEEKER")))
                .andExpect(status().isOk())
                .andReturn();
        assertFalse(thirdVsEmployer.getResponse().getContentAsString().contains(secretContent));

        MvcResult thirdVsSeeker = mockMvc.perform(get("/api/messages/conversation/" + seeker.getId())
                        .with(user(thirdPartySeeker.getEmail()).roles("JOB_SEEKER")))
                .andExpect(status().isOk())
                .andReturn();
        assertFalse(thirdVsSeeker.getResponse().getContentAsString().contains(secretContent));
    }

    @Test
    void messages_NonexistentReceiverRejected_AndSelfMessageBehaviorRecorded() throws Exception {
        mockMvc.perform(post("/api/messages")
                        .with(user(seeker.getEmail()).roles("JOB_SEEKER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "receiverId", 99999999L,
                                "content", "Hello nobody"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").exists());

        MvcResult selfResult = mockMvc.perform(post("/api/messages")
                        .with(user(seeker.getEmail()).roles("JOB_SEEKER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "receiverId", seeker.getId(),
                                "content", "Note to self"))))
                .andReturn();
        int status = selfResult.getResponse().getStatus();
        assertTrue(status == 201 || status == 400,
                "Unexpected HTTP status for self-message: " + status);
        if (status == 201) {
            JsonNode json = objectMapper.readTree(selfResult.getResponse().getContentAsString());
            assertFalse(json.get("read").asBoolean(), "New message should initialize read=false");
        }
    }
}
