package com.example.chat.dto;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
public class EventMessageResponse {
    private String eventId;
    private String messageId; // The actual message ID if the event type is 'message'
    private String participantName; // Anonymized participant info
    private String content;
    private LocalDateTime timestamp;
    private EventType type;

    public enum EventType {
        MESSAGE, JOIN, LEAVE, DISCONNECT, RECONNECT, EDIT_MESSAGE, DELETE_MESSAGE
    }
}
