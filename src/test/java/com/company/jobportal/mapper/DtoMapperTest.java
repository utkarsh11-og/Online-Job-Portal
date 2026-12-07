package com.company.jobportal.mapper;

import com.company.jobportal.dto.request.AdminCreateUserRequest;
import com.company.jobportal.dto.request.JobCreateRequest;
import com.company.jobportal.dto.request.RegisterRequest;
import com.company.jobportal.dto.response.ActivityLogResponse;
import com.company.jobportal.dto.response.AdminUserResponse;
import com.company.jobportal.dto.response.ApplicationResponse;
import com.company.jobportal.dto.response.FileUploadResponse;
import com.company.jobportal.dto.response.JobListingResponse;
import com.company.jobportal.dto.response.MessageResponse;
import com.company.jobportal.dto.response.SystemSettingResponse;
import com.company.jobportal.dto.response.UserProfileResponse;
import com.company.jobportal.dto.response.UserSummaryResponse;
import com.company.jobportal.model.ActivityLog;
import com.company.jobportal.model.Application;
import com.company.jobportal.model.JobListing;
import com.company.jobportal.model.Message;
import com.company.jobportal.model.SystemSetting;
import com.company.jobportal.model.UploadedFile;
import com.company.jobportal.model.User;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class DtoMapperTest {

    @Test
    void requestDtos_MapToEntities() {
        RegisterRequest reg = new RegisterRequest();
        reg.setName("Alice");
        reg.setEmail("alice@example.com");
        reg.setPassword("secret123!");
        reg.setRole("JOB_SEEKER");
        reg.setHeadline("Java Dev");
        User regUser = DtoMapper.toUserEntity(reg);
        assertEquals("Alice", regUser.getName());
        assertEquals("alice@example.com", regUser.getEmail());
        assertEquals("secret123!", regUser.getPassword());
        assertEquals("JOB_SEEKER", regUser.getRole());

        AdminCreateUserRequest adminReq = new AdminCreateUserRequest();
        adminReq.setName("Bob");
        adminReq.setEmail("bob@example.com");
        adminReq.setPassword("pass!");
        adminReq.setRole("EMPLOYER");
        User adminUser = DtoMapper.toUserEntity(adminReq);
        assertEquals("Bob", adminUser.getName());
        assertEquals("EMPLOYER", adminUser.getRole());

        JobCreateRequest jobReq = new JobCreateRequest();
        jobReq.setTitle("Staff Engineer");
        jobReq.setDescription("Architecture");
        jobReq.setRequirements("Java 21");
        jobReq.setSalary(250000.0);
        jobReq.setLocation("Remote");
        jobReq.setJobType("Full-time");
        JobListing job = DtoMapper.toJobListingEntity(jobReq);
        assertEquals("Staff Engineer", job.getTitle());
        assertEquals(250000.0, job.getSalary());
    }

    @Test
    void entities_MapToCleanResponseDtos() {
        User employer = new User();
        employer.setId(1L);
        employer.setName("Acme Corp");
        employer.setEmail("hr@acme.com");
        employer.setPassword("$2a$10$secretHash");
        employer.setRole("EMPLOYER");
        employer.setHeadline("Cloud Co");

        User seeker = new User();
        seeker.setId(2L);
        seeker.setName("Jane Doe");
        seeker.setEmail("jane@example.com");
        seeker.setPassword("$2a$10$anotherSecretHash");
        seeker.setRole("JOB_SEEKER");
        seeker.setHeadline("Backend Engineer");
        seeker.setSkills("Java, Spring Boot");

        JobListing job = new JobListing();
        job.setId(10L);
        job.setTitle("Backend Engineer");
        job.setDescription("Build APIs");
        job.setRequirements("Java");
        job.setSalary(150000.0);
        job.setCompanyName("Acme Corp");
        job.setEmployer(employer);
        job.setStatus("ACTIVE");
        job.setApprovalStatus("APPROVED");

        Application app = new Application();
        app.setId(20L);
        app.setJobSeeker(seeker);
        app.setJobListing(job);
        app.setResumeUrl("/api/files/abc.pdf");
        app.setCoverLetter("Hello");
        app.setStatus("PENDING");

        Message msg = new Message();
        msg.setId(30L);
        msg.setSender(seeker);
        msg.setReceiver(employer);
        msg.setJobListing(null);
        msg.setContent("Interested!");
        msg.setRead(false);

        ActivityLog log = new ActivityLog("jane@example.com", "JOB_SEEKER", "APPLICATION_SUBMITTED", "Applied");
        log.setId(40L);

        SystemSetting setting = new SystemSetting("MAX_APPLICATIONS_PER_DAY", "20", "Daily limit");
        setting.setId(50L);

        UploadedFile file = new UploadedFile();
        file.setStoredFileName("uuid-cv.pdf");
        file.setOriginalFileName("cv.pdf");
        file.setContentType("application/pdf");
        file.setFileSize(2048L);
        file.setUploadedAt(LocalDateTime.now());

        UserProfileResponse profile = DtoMapper.toUserProfileResponse(seeker);
        assertEquals("jane@example.com", profile.getEmail());

        AdminUserResponse adminView = DtoMapper.toAdminUserResponse(employer);
        assertEquals("hr@acme.com", adminView.getEmail());

        UserSummaryResponse contact = DtoMapper.toUserSummaryResponse(employer);
        assertEquals("Acme Corp", contact.getName());
        assertEquals("EMPLOYER", contact.getRole());

        JobListingResponse jobDto = DtoMapper.toJobListingResponse(job);
        assertEquals(1L, jobDto.getEmployer().getId());
        assertEquals("Acme Corp", jobDto.getEmployer().getName());

        ApplicationResponse appDto = DtoMapper.toApplicationResponse(app);
        assertEquals("Jane Doe", appDto.getJobSeeker().getName());
        assertEquals("Backend Engineer", appDto.getJobListing().getTitle());
        assertEquals("Acme Corp", appDto.getJobListing().getEmployer().getName());

        MessageResponse msgDto = DtoMapper.toMessageResponse(msg);
        assertNull(msgDto.getJobListing());
        assertEquals("Interested!", msgDto.getContent());
        assertFalse(msgDto.isRead());

        ActivityLogResponse logDto = DtoMapper.toActivityLogResponse(log);
        assertEquals("APPLICATION_SUBMITTED", logDto.getAction());

        SystemSettingResponse settingDto = DtoMapper.toSystemSettingResponse(setting);
        assertEquals("MAX_APPLICATIONS_PER_DAY", settingDto.getSettingKey());

        FileUploadResponse fileDto = DtoMapper.toFileUploadResponse(file);
        assertEquals("uuid-cv.pdf", fileDto.getFileName());
        assertEquals("/api/files/uuid-cv.pdf", fileDto.getFileUrl());
        assertEquals(2048L, fileDto.getSize());
    }
}
