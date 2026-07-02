package com.example.chat.dto;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
public class EventMessageResponse {
    private String eventId;
    private String clientEventId;
    private Long sequenceNumber;
    private String participantId;
    private String userId;
    private String content;
    private LocalDateTime timestamp;
    private EventType type;
    private boolean duplicate;

    public enum EventType {
        MESSAGE, JOIN, LEAVE, DISCONNECT, RECONNECT, EDIT_MESSAGE, DELETE_MESSAGE
    }
}
