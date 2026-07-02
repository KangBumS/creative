package com.example.chat.dto;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
public class EventMessageRequest {
    private String clientEventId;
    private String participantId;
    private String userId;
    private String eventType;
    private String messageContent;
    private String payload;
    private LocalDateTime clientTimestamp;
}
