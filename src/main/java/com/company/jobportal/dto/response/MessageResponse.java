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
public class MessageResponse {
    private Long id;
    private UserSummaryResponse sender;
    private UserSummaryResponse receiver;
    private MessageJobSummaryResponse jobListing;
    private String content;
    private boolean read;
    private LocalDateTime sentAt;
}
