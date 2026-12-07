package com.company.jobportal.mapper;

import com.company.jobportal.dto.request.AdminCreateUserRequest;
import com.company.jobportal.dto.request.AdminUpdateUserRequest;
import com.company.jobportal.dto.request.JobCreateRequest;
import com.company.jobportal.dto.request.JobUpdateRequest;
import com.company.jobportal.dto.request.RegisterRequest;
import com.company.jobportal.dto.response.ActivityLogResponse;
import com.company.jobportal.dto.response.AdminUserResponse;
import com.company.jobportal.dto.response.ApplicantSummaryResponse;
import com.company.jobportal.dto.response.ApplicationJobSummaryResponse;
import com.company.jobportal.dto.response.ApplicationResponse;
import com.company.jobportal.dto.response.EmployerSummaryResponse;
import com.company.jobportal.dto.response.FileUploadResponse;
import com.company.jobportal.dto.response.JobListingResponse;
import com.company.jobportal.dto.response.MessageJobSummaryResponse;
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

import java.util.List;

/**
 * Explicit entity-to-DTO and DTO-to-entity mapper ensuring REST endpoints never expose
 * JPA entities, password hashes, filesystem paths, or lazy-loaded associations.
 */
public final class DtoMapper {

    private DtoMapper() {
    }

    public static User toUserEntity(RegisterRequest request) {
        User user = new User();
        user.setName(request.getName());
        user.setEmail(request.getEmail());
        user.setPassword(request.getPassword());
        user.setRole(request.getRole());
        user.setHeadline(request.getHeadline());
        user.setSkills(request.getSkills());
        user.setResumeUrl(request.getResumeUrl());
        user.setPhone(request.getPhone());
        return user;
    }

    public static User toUserEntity(AdminCreateUserRequest request) {
        User user = new User();
        user.setName(request.getName());
        user.setEmail(request.getEmail());
        user.setPassword(request.getPassword());
        user.setRole(request.getRole());
        user.setHeadline(request.getHeadline());
        user.setSkills(request.getSkills());
        user.setResumeUrl(request.getResumeUrl());
        user.setPhone(request.getPhone());
        return user;
    }

    public static User toUserEntity(AdminUpdateUserRequest request) {
        User user = new User();
        user.setName(request.getName());
        user.setEmail(request.getEmail());
        user.setPassword(request.getPassword());
        user.setRole(request.getRole());
        user.setHeadline(request.getHeadline());
        user.setSkills(request.getSkills());
        user.setResumeUrl(request.getResumeUrl());
        user.setPhone(request.getPhone());
        return user;
    }

    public static JobListing toJobListingEntity(JobCreateRequest request) {
        JobListing job = new JobListing();
        job.setTitle(request.getTitle());
        job.setDescription(request.getDescription());
        job.setRequirements(request.getRequirements());
        job.setSalary(request.getSalary());
        job.setCompanyName(request.getCompanyName());
        job.setLocation(request.getLocation());
        job.setJobType(request.getJobType());
        job.setStatus(request.getStatus());
        return job;
    }

    public static JobListing toJobListingEntity(JobUpdateRequest request) {
        JobListing job = new JobListing();
        job.setTitle(request.getTitle());
        job.setDescription(request.getDescription());
        job.setRequirements(request.getRequirements());
        job.setSalary(request.getSalary());
        job.setCompanyName(request.getCompanyName());
        job.setLocation(request.getLocation());
        job.setJobType(request.getJobType());
        job.setStatus(request.getStatus());
        return job;
    }

    public static UserProfileResponse toUserProfileResponse(User user) {
        if (user == null) {
            return null;
        }
        return UserProfileResponse.builder()
                .id(user.getId())
                .name(user.getName())
                .email(user.getEmail())
                .role(user.getRole())
                .headline(user.getHeadline())
                .skills(user.getSkills())
                .resumeUrl(user.getResumeUrl())
                .phone(user.getPhone())
                .createdAt(user.getCreatedAt())
                .updatedAt(user.getUpdatedAt())
                .build();
    }

    public static AdminUserResponse toAdminUserResponse(User user) {
        if (user == null) {
            return null;
        }
        return AdminUserResponse.builder()
                .id(user.getId())
                .name(user.getName())
                .email(user.getEmail())
                .role(user.getRole())
                .headline(user.getHeadline())
                .skills(user.getSkills())
                .resumeUrl(user.getResumeUrl())
                .phone(user.getPhone())
                .createdAt(user.getCreatedAt())
                .updatedAt(user.getUpdatedAt())
                .build();
    }

    public static UserSummaryResponse toUserSummaryResponse(User user) {
        if (user == null) {
            return null;
        }
        return UserSummaryResponse.builder()
                .id(user.getId())
                .name(user.getName())
                .role(user.getRole())
                .headline(user.getHeadline())
                .build();
    }

    public static ApplicantSummaryResponse toApplicantSummaryResponse(User user) {
        if (user == null) {
            return null;
        }
        return ApplicantSummaryResponse.builder()
                .id(user.getId())
                .name(user.getName())
                .email(user.getEmail())
                .headline(user.getHeadline())
                .skills(user.getSkills())
                .build();
    }

    public static EmployerSummaryResponse toEmployerSummaryResponse(User user) {
        if (user == null) {
            return null;
        }
        return EmployerSummaryResponse.builder()
                .id(user.getId())
                .name(user.getName())
                .build();
    }

    public static JobListingResponse toJobListingResponse(JobListing job) {
        if (job == null) {
            return null;
        }
        return JobListingResponse.builder()
                .id(job.getId())
                .title(job.getTitle())
                .description(job.getDescription())
                .requirements(job.getRequirements())
                .salary(job.getSalary())
                .companyName(job.getCompanyName())
                .location(job.getLocation())
                .jobType(job.getJobType())
                .employer(toEmployerSummaryResponse(job.getEmployer()))
                .status(job.getStatus())
                .approvalStatus(job.getApprovalStatus())
                .createdAt(job.getCreatedAt())
                .updatedAt(job.getUpdatedAt())
                .build();
    }

    public static ApplicationJobSummaryResponse toApplicationJobSummaryResponse(JobListing job) {
        if (job == null) {
            return null;
        }
        return ApplicationJobSummaryResponse.builder()
                .id(job.getId())
                .title(job.getTitle())
                .companyName(job.getCompanyName())
                .status(job.getStatus())
                .approvalStatus(job.getApprovalStatus())
                .employer(toEmployerSummaryResponse(job.getEmployer()))
                .build();
    }

    public static ApplicationResponse toApplicationResponse(Application application) {
        if (application == null) {
            return null;
        }
        return ApplicationResponse.builder()
                .id(application.getId())
                .jobSeeker(toApplicantSummaryResponse(application.getJobSeeker()))
                .jobListing(toApplicationJobSummaryResponse(application.getJobListing()))
                .resumeUrl(application.getResumeUrl())
                .coverLetter(application.getCoverLetter())
                .status(application.getStatus())
                .appliedAt(application.getAppliedAt())
                .updatedAt(application.getUpdatedAt())
                .build();
    }

    public static MessageJobSummaryResponse toMessageJobSummaryResponse(JobListing job) {
        if (job == null) {
            return null;
        }
        return MessageJobSummaryResponse.builder()
                .id(job.getId())
                .title(job.getTitle())
                .build();
    }

    public static MessageResponse toMessageResponse(Message message) {
        if (message == null) {
            return null;
        }
        return MessageResponse.builder()
                .id(message.getId())
                .sender(toUserSummaryResponse(message.getSender()))
                .receiver(toUserSummaryResponse(message.getReceiver()))
                .jobListing(toMessageJobSummaryResponse(message.getJobListing()))
                .content(message.getContent())
                .read(message.isRead())
                .sentAt(message.getSentAt())
                .build();
    }

    public static ActivityLogResponse toActivityLogResponse(ActivityLog log) {
        if (log == null) {
            return null;
        }
        return ActivityLogResponse.builder()
                .id(log.getId())
                .userEmail(log.getUserEmail())
                .userRole(log.getUserRole())
                .action(log.getAction())
                .details(log.getDetails())
                .timestamp(log.getTimestamp())
                .build();
    }

    public static SystemSettingResponse toSystemSettingResponse(SystemSetting setting) {
        if (setting == null) {
            return null;
        }
        return SystemSettingResponse.builder()
                .id(setting.getId())
                .settingKey(setting.getSettingKey())
                .settingValue(setting.getSettingValue())
                .description(setting.getDescription())
                .updatedAt(setting.getUpdatedAt())
                .build();
    }

    public static FileUploadResponse toFileUploadResponse(UploadedFile file) {
        if (file == null) {
            return null;
        }
        String storedName = file.getStoredFileName();
        return FileUploadResponse.builder()
                .fileName(storedName)
                .originalFileName(file.getOriginalFileName())
                .fileUrl("/api/files/" + storedName)
                .contentType(file.getContentType())
                .size(file.getFileSize())
                .uploadedAt(file.getUploadedAt())
                .build();
    }

    public static List<JobListingResponse> toJobListingResponses(List<JobListing> jobs) {
        return jobs.stream().map(DtoMapper::toJobListingResponse).toList();
    }

    public static List<ApplicationResponse> toApplicationResponses(List<Application> applications) {
        return applications.stream().map(DtoMapper::toApplicationResponse).toList();
    }

    public static List<MessageResponse> toMessageResponses(List<Message> messages) {
        return messages.stream().map(DtoMapper::toMessageResponse).toList();
    }

    public static List<UserSummaryResponse> toUserSummaryResponses(List<User> users) {
        return users.stream().map(DtoMapper::toUserSummaryResponse).toList();
    }

    public static List<AdminUserResponse> toAdminUserResponses(List<User> users) {
        return users.stream().map(DtoMapper::toAdminUserResponse).toList();
    }

    public static List<ActivityLogResponse> toActivityLogResponses(List<ActivityLog> logs) {
        return logs.stream().map(DtoMapper::toActivityLogResponse).toList();
    }

    public static List<SystemSettingResponse> toSystemSettingResponses(List<SystemSetting> settings) {
        return settings.stream().map(DtoMapper::toSystemSettingResponse).toList();
    }
}
