package com.example.chat.dto;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
public class EventMessageRequest {
    private String participantId; // Who is sending the message
    private String messageContent; // The actual message text
    private LocalDateTime clientTimestamp; // Client's timestamp for ordering/deduplication
}
