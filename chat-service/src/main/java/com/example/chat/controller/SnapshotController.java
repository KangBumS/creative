package com.example.chat.controller;

import com.example.chat.domain.Session;
import com.example.chat.domain.Snapshot;
import com.example.chat.repository.SessionRepository;
import com.example.chat.repository.SnapshotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.Optional;

@RestController
@RequestMapping("/api/sessions/{sessionId}/snapshots")
@RequiredArgsConstructor
public class SnapshotController {

    private final SnapshotRepository snapshotRepository;
    private final SessionRepository sessionRepository;

    @PostMapping
    public ResponseEntity<String> createSnapshot(@PathVariable String sessionId) {
        Session session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new IllegalArgumentException("Session not found"));

        // In a real scenario, this would involve processing events up to a certain point
        // and serializing the aggregated state into statePayload.
        // For now, it's a placeholder.
        Snapshot snapshot = new Snapshot();
        snapshot.setSession(session);
        snapshot.setSnapshotTime(LocalDateTime.now());
        snapshot.setEventSequence(0L); // Placeholder
        snapshot.setStatePayload("{ \"status\": \"dummy_snapshot\", \"messages_count\": 0 }"); // Placeholder JSON
        snapshotRepository.save(snapshot);
        return ResponseEntity.ok("Snapshot created");
    }

    @GetMapping("/latest")
    public ResponseEntity<Snapshot> getLatestSnapshot(@PathVariable String sessionId) {
        Session session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new IllegalArgumentException("Session not found"));
        Optional<Snapshot> latestSnapshot = snapshotRepository.findTopBySessionOrderByEventSequenceDesc(session);
        return latestSnapshot.map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }
}
