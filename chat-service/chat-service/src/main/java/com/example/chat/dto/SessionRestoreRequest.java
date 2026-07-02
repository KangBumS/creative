package com.example.chat.dto;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
public class SessionRestoreRequest {
    private LocalDateTime restorePoint; // The specific point in time to restore to
}
