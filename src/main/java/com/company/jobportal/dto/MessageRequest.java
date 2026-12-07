package com.company.jobportal.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class MessageRequest {
    @NotNull(message = "receiverId is required")
    @Positive(message = "receiverId must be positive")
    private Long receiverId;

    @Positive(message = "jobListingId must be positive")
    private Long jobListingId;

    @NotBlank(message = "Message content is required")
    @Size(max = 3000, message = "Message content must not exceed 3000 characters")
    private String content;
}
