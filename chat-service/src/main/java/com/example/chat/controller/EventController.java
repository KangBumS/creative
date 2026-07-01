package com.example.chat.controller;

import com.example.chat.dto.EventMessageResponse;
import com.example.chat.domain.Event;
import com.example.chat.repository.EventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/sessions/{sessionId}/events")
@RequiredArgsConstructor
public class EventController {

    private final EventRepository eventRepository;

    @GetMapping
    public ResponseEntity<List<Event>> getEvents(
            @PathVariable String sessionId,
            @RequestParam(required = false) Long from,
            @RequestParam(required = false) Long to) {
        // Fetch events by sequence number range for debugging/validation
        return ResponseEntity.ok(List.of());
    }
}