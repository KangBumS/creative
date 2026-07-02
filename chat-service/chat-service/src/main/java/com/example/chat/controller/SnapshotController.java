package com.example.chat.controller;

import com.example.chat.domain.Session;
import com.example.chat.domain.Snapshot;
import com.example.chat.repository.SnapshotRepository;
import com.example.chat.repository.SessionRepository;
import com.example.chat.service.ChatService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Optional;

@RestController
@RequestMapping("/api/sessions/{sessionId}/snapshots")
@RequiredArgsConstructor
public class SnapshotController {

    private final SnapshotRepository snapshotRepository;
    private final SessionRepository sessionRepository;
    private final ChatService chatService;

    @PostMapping
    public ResponseEntity<Snapshot> createSnapshot(@PathVariable String sessionId) {
        return ResponseEntity.ok(chatService.createSnapshot(sessionId));
    }

    @GetMapping("/latest")
    public ResponseEntity<Snapshot> getLatestSnapshot(@PathVariable String sessionId) {
        Session session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new IllegalArgumentException("Session not found"));
        Optional<Snapshot> latestSnapshot = snapshotRepository.findTopBySessionOrderByEventSequenceDesc(session);
        return latestSnapshot.map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }
}
