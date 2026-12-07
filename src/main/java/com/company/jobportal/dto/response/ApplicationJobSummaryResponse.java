package com.company.jobportal.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApplicationJobSummaryResponse {
    private Long id;
    private String title;
    private String companyName;
    private String status;
    private String approvalStatus;
    private EmployerSummaryResponse employer;
}
