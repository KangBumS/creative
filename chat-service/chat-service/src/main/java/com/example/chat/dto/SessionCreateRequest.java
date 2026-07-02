package com.example.chat.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class SessionCreateRequest {
    private String createdBy;
    private String initialParticipantUserId;
}
