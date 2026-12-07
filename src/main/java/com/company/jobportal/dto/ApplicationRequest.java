package com.company.jobportal.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ApplicationRequest {
    @NotNull(message = "jobListingId is required")
    @Positive(message = "jobListingId must be positive")
    private Long jobListingId;

    @Size(max = 2000, message = "Cover letter must not exceed 2000 characters")
    private String coverLetter;

    @Size(max = 255, message = "Resume URL must not exceed 255 characters")
    private String resumeUrl;
}
