package com.company.jobportal.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class JobApprovalUpdateRequest {
    @NotBlank(message = "approvalStatus is required")
    @Size(max = 50, message = "approvalStatus must not exceed 50 characters")
    private String approvalStatus;
}
