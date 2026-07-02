package com.example.chat.dto;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
public class SessionRestoreResponse {
    private String sessionId;
    private LocalDateTime restorePoint;
    private Long restoredThroughSequence;
    private List<EventMessageResponse> events;
    private List<ParticipantInfo> participants;

    @Getter
    @Setter
    public static class ParticipantInfo {
        private String participantId;
        private String userId;
        private String status; // ONLINE/OFFLINE
        private LocalDateTime joinTime;
        private LocalDateTime leaveTime;
    }
}
