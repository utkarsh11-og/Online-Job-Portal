package com.company.jobportal.controller;

import com.company.jobportal.model.Application;
import com.company.jobportal.model.JobListing;
import com.company.jobportal.model.UploadedFile;
import com.company.jobportal.model.User;
import com.company.jobportal.repository.ApplicationRepository;
import com.company.jobportal.repository.JobListingRepository;
import com.company.jobportal.repository.UploadedFileRepository;
import com.company.jobportal.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "file.upload-dir=target/test-uploads")
class FileUploadSecurityIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private UploadedFileRepository uploadedFileRepository;

    @Autowired
    private JobListingRepository jobListingRepository;

    @Autowired
    private UserRepository userRepository;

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

    private String registerAndLogin(String name, String email, String password, String role) throws Exception {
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

    private byte[] validPdfBytes() {
        return "%PDF-1.4\n1 0 obj\n<< /Type /Catalog >>\nendobj\n%%EOF".getBytes(StandardCharsets.US_ASCII);
    }

    private byte[] validDocBytes() {
        return new byte[]{
                (byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0,
                (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1,
                0x00, 0x00, 0x00, 0x00
        };
    }

    private byte[] validDocxBytes() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            zos.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zos.write("<Types/>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("word/document.xml"));
            zos.write("<w:document/>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return baos.toByteArray();
    }

    @Test
    void unauthenticatedUploadAndDownload_AreRejected() throws Exception {
        MockMultipartFile pdf = new MockMultipartFile(
                "file", "resume.pdf", "application/pdf", validPdfBytes());

        mockMvc.perform(multipart("/api/files/upload").file(pdf))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/files/some-file.pdf"))
                .andExpect(status().isForbidden());
    }

    @Test
    void employerCannotUpload_SeekerAndAdminCanUploadValidResumes() throws Exception {
        String employerToken = loginAndGetToken("employer@techcorp.com", "employer123");
        String seekerToken = loginAndGetToken("seeker@example.com", "seeker123");
        String adminToken = loginAndGetToken("admin@jobportal.com", "admin123");

        MockMultipartFile pdf = new MockMultipartFile(
                "file", "cv.pdf", "application/pdf", validPdfBytes());

        mockMvc.perform(multipart("/api/files/upload")
                        .file(pdf)
                        .header("Authorization", "Bearer " + employerToken))
                .andExpect(status().isForbidden());

        MockMultipartFile doc = new MockMultipartFile(
                "file", "legacy.doc", "application/msword", validDocBytes());
        mockMvc.perform(multipart("/api/files/upload")
                        .file(doc)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fileName").exists());

        MockMultipartFile docx = new MockMultipartFile(
                "file", "cv.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                validDocxBytes());

        MvcResult uploadResult = mockMvc.perform(multipart("/api/files/upload")
                        .file(docx)
                        .header("Authorization", "Bearer " + seekerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fileName").exists())
                .andExpect(jsonPath("$.fileUrl").exists())
                .andReturn();

        String storedFileName = objectMapper.readTree(uploadResult.getResponse().getContentAsString())
                .get("fileName").asText();
        UploadedFile meta = uploadedFileRepository.findByStoredFileName(storedFileName).orElseThrow();
        assertEquals("cv.docx", meta.getOriginalFileName());
        assertEquals("seeker@example.com", meta.getOwner().getEmail());
    }

    @Test
    void upload_RejectsDisallowedSpoofedEmptyAndOversizedFiles() throws Exception {
        String seekerToken = loginAndGetToken("seeker@example.com", "seeker123");

        MockMultipartFile html = new MockMultipartFile(
                "file", "xss.html", "text/html", "<script>alert(1)</script>".getBytes());
        mockMvc.perform(multipart("/api/files/upload")
                        .file(html)
                        .header("Authorization", "Bearer " + seekerToken))
                .andExpect(status().isBadRequest());

        MockMultipartFile spoofedPdf = new MockMultipartFile(
                "file", "fake.pdf", "application/pdf", "<html>not a pdf</html>".getBytes());
        mockMvc.perform(multipart("/api/files/upload")
                        .file(spoofedPdf)
                        .header("Authorization", "Bearer " + seekerToken))
                .andExpect(status().isBadRequest());

        MockMultipartFile empty = new MockMultipartFile(
                "file", "empty.pdf", "application/pdf", new byte[0]);
        mockMvc.perform(multipart("/api/files/upload")
                        .file(empty)
                        .header("Authorization", "Bearer " + seekerToken))
                .andExpect(status().isBadRequest());

        byte[] oversized = new byte[10 * 1024 * 1024 + 1];
        System.arraycopy(validPdfBytes(), 0, oversized, 0, 5);
        MockMultipartFile bigPdf = new MockMultipartFile(
                "file", "big.pdf", "application/pdf", oversized);
        mockMvc.perform(multipart("/api/files/upload")
                        .file(bigPdf)
                        .header("Authorization", "Bearer " + seekerToken))
                .andExpect(status().isBadRequest());
    }

    @Test
    void download_EnforcesOwnershipAndSafeHeaders() throws Exception {
        String seeker1Email = "fseeker1_" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        String seeker2Email = "fseeker2_" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        String seeker1Token = registerAndLogin("Seeker One", seeker1Email, "pass123", "JOB_SEEKER");
        String seeker2Token = registerAndLogin("Seeker Two", seeker2Email, "pass123", "JOB_SEEKER");
        String adminToken = loginAndGetToken("admin@jobportal.com", "admin123");
        String employer1Token = loginAndGetToken("employer@techcorp.com", "employer123");
        String employer2Token = loginAndGetToken("hr@innovatelabs.io", "employer123");

        // Seeker 1 uploads a valid PDF resume
        MockMultipartFile pdf = new MockMultipartFile(
                "file", "my-resume.pdf", "application/pdf", validPdfBytes());
        MvcResult uploadResult = mockMvc.perform(multipart("/api/files/upload")
                        .file(pdf)
                        .header("Authorization", "Bearer " + seeker1Token))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode uploadJson = objectMapper.readTree(uploadResult.getResponse().getContentAsString());
        String fileName = uploadJson.get("fileName").asText();
        String fileUrl = uploadJson.get("fileUrl").asText();

        // Owner can download with safe headers
        MvcResult dlResult = mockMvc.perform(get(fileUrl)
                        .header("Authorization", "Bearer " + seeker1Token))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andReturn();
        String contentDisp = dlResult.getResponse().getHeader(HttpHeaders.CONTENT_DISPOSITION);
        assertNotNull(contentDisp);
        assertTrue(contentDisp.startsWith("attachment;"));

        // Admin can download
        mockMvc.perform(get(fileUrl).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // Unrelated seeker and unrelated employers are denied
        mockMvc.perform(get(fileUrl).header("Authorization", "Bearer " + seeker2Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(fileUrl).header("Authorization", "Bearer " + employer1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(fileUrl).header("Authorization", "Bearer " + employer2Token))
                .andExpect(status().isForbidden());

        // Seeker 1 applies to Employer 1's job with this resume
        User employer1 = userRepository.findByEmail("employer@techcorp.com").orElseThrow();
        JobListing emp1Job = jobListingRepository.findByEmployerId(employer1.getId()).stream().findFirst().orElseThrow();

        mockMvc.perform(post("/api/applications")
                        .header("Authorization", "Bearer " + seeker1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "jobListingId", emp1Job.getId(),
                                "coverLetter", "Attached my resume",
                                "resumeUrl", fileUrl))))
                .andExpect(status().isCreated());

        // Owning employer can now download, while unrelated employer2 is still denied
        mockMvc.perform(get(fileUrl).header("Authorization", "Bearer " + employer1Token))
                .andExpect(status().isOk());
        mockMvc.perform(get(fileUrl).header("Authorization", "Bearer " + employer2Token))
                .andExpect(status().isForbidden());

        // Path traversal attempt via encoded slash/dot-dot is denied
        mockMvc.perform(get("/api/files/..%5Capplication.properties")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().is4xxClientError());
        assertFalse(fileName.contains(".."));
    }

    @Test
    void download_DeniesEmployerWhenApplicantReferencesAnotherUsersFile() throws Exception {
        String seeker1Email = "owner_" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        String seeker2Email = "spoof_" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        String seeker1Token = registerAndLogin("File Owner", seeker1Email, "pass123", "JOB_SEEKER");
        String seeker2Token = registerAndLogin("Other Applicant", seeker2Email, "pass123", "JOB_SEEKER");
        String adminToken = loginAndGetToken("admin@jobportal.com", "admin123");
        String employer2Token = loginAndGetToken("hr@innovatelabs.io", "employer123");

        // Seeker 1 uploads their own resume
        MockMultipartFile pdf = new MockMultipartFile(
                "file", "owner-resume.pdf", "application/pdf", validPdfBytes());
        MvcResult uploadResult = mockMvc.perform(multipart("/api/files/upload")
                        .file(pdf)
                        .header("Authorization", "Bearer " + seeker1Token))
                .andExpect(status().isOk())
                .andReturn();
        String fileUrl = objectMapper.readTree(uploadResult.getResponse().getContentAsString())
                .get("fileUrl").asText();

        // Seeker 2 attempting to apply via API using Seeker 1's file URL is rejected (DM-04 resume ownership)
        User employer2 = userRepository.findByEmail("hr@innovatelabs.io").orElseThrow();
        JobListing emp2Job = jobListingRepository.findByEmployerId(employer2.getId()).stream()
                .filter(j -> "APPROVED".equalsIgnoreCase(j.getApprovalStatus()))
                .findFirst().orElseThrow();

        mockMvc.perform(post("/api/applications")
                        .header("Authorization", "Bearer " + seeker2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "jobListingId", emp2Job.getId(),
                                "coverLetter", "Referencing another user's resume",
                                "resumeUrl", fileUrl))))
                .andExpect(status().isForbidden());

        // Even if a legacy/spoofed application record references Seeker 1's file URL, Employer 2 must still be denied on download (JS-006.1)
        User seeker2 = userRepository.findByEmail(seeker2Email).orElseThrow();
        Application legacySpoof = new Application();
        legacySpoof.setJobSeeker(seeker2);
        legacySpoof.setJobListing(emp2Job);
        legacySpoof.setCoverLetter("Legacy reference");
        legacySpoof.setResumeUrl(fileUrl);
        applicationRepository.saveAndFlush(legacySpoof);

        // Employer 2 must STILL be denied because Seeker 2 does not own the uploaded file
        mockMvc.perform(get(fileUrl).header("Authorization", "Bearer " + employer2Token))
                .andExpect(status().isForbidden());

        // File owner and ADMIN retain access
        mockMvc.perform(get(fileUrl).header("Authorization", "Bearer " + seeker1Token))
                .andExpect(status().isOk());
        mockMvc.perform(get(fileUrl).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
    }
}
