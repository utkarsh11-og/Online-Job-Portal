package com.company.jobportal.dto.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class JobCreateRequest {
    @NotBlank(message = "Job title is required")
    @Size(max = 255, message = "Title must not exceed 255 characters")
    private String title;

    @NotBlank(message = "Job description is required")
    @Size(max = 3000, message = "Description must not exceed 3000 characters")
    private String description;

    @NotBlank(message = "Job requirements are required")
    @Size(max = 2000, message = "Requirements must not exceed 2000 characters")
    private String requirements;

    @NotNull(message = "Salary is required")
    @Positive(message = "Salary must be positive")
    @DecimalMax(value = "100000000.0", message = "Salary exceeds maximum allowed limit")
    private Double salary;

    @Size(max = 255, message = "Company name must not exceed 255 characters")
    private String companyName;

    @Size(max = 255, message = "Location must not exceed 255 characters")
    private String location;

    @Size(max = 255, message = "Job type must not exceed 255 characters")
    private String jobType;

    @Size(max = 50, message = "Status must not exceed 50 characters")
    private String status;
}
