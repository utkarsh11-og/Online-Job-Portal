package com.company.jobportal.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class JobListingResponse {
    private Long id;
    private String title;
    private String description;
    private String requirements;
    private Double salary;
    private String companyName;
    private String location;
    private String jobType;
    private EmployerSummaryResponse employer;
    private String status;
    private String approvalStatus;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
