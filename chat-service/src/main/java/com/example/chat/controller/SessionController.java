package com.example.chat.controller;

import com.example.chat.dto.*;
import com.example.chat.domain.Session;
import com.example.chat.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/sessions")
@RequiredArgsConstructor
public class SessionController {

    private final SessionRepository sessionRepository;
    private final ParticipantRepository participantRepository;
    private final EventRepository eventRepository;

    @PostMapping
    public ResponseEntity<SessionCreateResponse> createSession(@RequestBody SessionCreateRequest request) {
        Session session = new Session();
        session.setCreatedBy(request.getCreatedBy());
        session.setStartTime(LocalDateTime.now());
        session.setStatus("ONGOING");
        session = sessionRepository.save(session);

        // Auto-join creator as participant
        if (request.getInitialParticipantUserId() != null) {
            Participant participant = new Participant();
            participant.setSession(session);
            participant.setUserId(request.getInitialParticipantUserId());
            participant.setJoinTime(LocalDateTime.now());
            participant.setStatus("ONLINE");
            participantRepository.save(participant);
        }

        SessionCreateResponse response = new SessionCreateResponse();
        response.setSessionId(session.getSessionId());
        response.setCreatedAt(session.getStartTime());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/{sessionId}/join")
    public ResponseEntity<String> joinSession(@PathVariable String sessionId,
                                              @RequestParam String userId) {
        Session session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new IllegalArgumentException("Session not found"));
        Participant participant = new Participant();
        participant.setSession(session);
        participant.setUserId(userId);
        participant.setJoinTime(LocalDateTime.now());
        participant.setStatus("ONLINE");
        participantRepository.save(participant);
        return ResponseEntity.ok("Joined session");
    }

    @PostMapping("/{sessionId}/events")
    public ResponseEntity<String> postEvent(@PathVariable String sessionId,
                                            @RequestBody EventMessageRequest request) {
        // Implementation would validate session, participant, store event with sequence number, etc.
        return ResponseEntity.ok("Event posted");
    }

    @PostMapping("/{sessionId}/end")
    public ResponseEntity<String> endSession(@PathVariable String sessionId) {
        Session session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new IllegalArgumentException("Session not found"));
        session.setEndTime(LocalDateTime.now());
        session.setStatus("COMPLETED");
        sessionRepository.save(session);
        return ResponseEntity.ok("Session ended");
    }

    @GetMapping
    public ResponseEntity<List<Session>> listSessions(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String userId) {
        // Implement filtering logic
        return ResponseEntity.ok(sessionRepository.findAll());
    }

    @GetMapping("/{sessionId}/timeline")
    public ResponseEntity<List<EventMessageResponse>> getTimeline(
            @PathVariable String sessionId,
            @RequestParam(required = false) String at) {
        // Implementation to restore session state at a specific time using snapshots/replay
        return ResponseEntity.ok(List.of());
    }
}