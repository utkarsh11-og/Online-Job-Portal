package com.company.jobportal.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ProfileUpdateRequest {
    @Size(max = 255, message = "Name must not exceed 255 characters")
    private String name;

    @Size(max = 255, message = "Headline must not exceed 255 characters")
    private String headline;

    @Size(max = 1000, message = "Skills must not exceed 1000 characters")
    private String skills;

    @Size(max = 255, message = "Resume URL must not exceed 255 characters")
    private String resumeUrl;

    @Size(max = 255, message = "Phone must not exceed 255 characters")
    private String phone;
}
