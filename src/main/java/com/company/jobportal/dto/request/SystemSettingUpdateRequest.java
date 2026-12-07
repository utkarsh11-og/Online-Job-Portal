package com.company.jobportal.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class SystemSettingUpdateRequest {
    @NotNull(message = "Setting value is required")
    @Size(max = 1000, message = "Setting value must not exceed 1000 characters")
    private String value;

    @Size(max = 255, message = "Description must not exceed 255 characters")
    private String description;
}
