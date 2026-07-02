package com.example.chat.controller;

import com.example.chat.domain.Session;
import com.example.chat.dto.EventMessageRequest;
import com.example.chat.dto.EventMessageResponse;
import com.example.chat.dto.SessionCreateRequest;
import com.example.chat.dto.SessionCreateResponse;
import com.example.chat.dto.SessionRestoreResponse;
import com.example.chat.service.ChatService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/sessions")
@RequiredArgsConstructor
public class SessionController {

    private final ChatService chatService;

    @PostMapping
    public ResponseEntity<SessionCreateResponse> createSession(@RequestBody SessionCreateRequest request) {
        return ResponseEntity.ok(chatService.createSession(request));
    }

    @PostMapping("/{sessionId}/join")
    public ResponseEntity<String> joinSession(@PathVariable String sessionId,
                                              @RequestParam String userId) {
        chatService.join(sessionId, userId);
        return ResponseEntity.ok("Joined session");
    }

    @PostMapping("/{sessionId}/leave")
    public ResponseEntity<String> leaveSession(@PathVariable String sessionId,
                                               @RequestParam String userId) {
        chatService.leave(sessionId, userId);
        return ResponseEntity.ok("Left session");
    }

    @PostMapping("/{sessionId}/events")
    public ResponseEntity<EventMessageResponse> postEvent(@PathVariable String sessionId,
                                                          @RequestBody EventMessageRequest request) {
        return ResponseEntity.ok(chatService.appendEvent(sessionId, request));
    }

    @PostMapping("/{sessionId}/end")
    public ResponseEntity<String> endSession(@PathVariable String sessionId) {
        chatService.endSession(sessionId);
        return ResponseEntity.ok("Session ended");
    }

    @GetMapping
    public ResponseEntity<List<Session>> listSessions(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String userId) {
        return ResponseEntity.ok(chatService.listSessions(status, userId));
    }

    @GetMapping("/{sessionId}/timeline")
    public ResponseEntity<SessionRestoreResponse> getTimeline(
            @PathVariable String sessionId,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime at) {
        return ResponseEntity.ok(chatService.restore(sessionId, at));
    }
}
