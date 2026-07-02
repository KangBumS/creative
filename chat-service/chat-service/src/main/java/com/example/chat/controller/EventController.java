package com.example.chat.controller;

import com.example.chat.domain.Event;
import com.example.chat.service.ChatService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/sessions/{sessionId}/events")
@RequiredArgsConstructor
public class EventController {

    private final ChatService chatService;

    @GetMapping
    public ResponseEntity<List<Event>> getEvents(
            @PathVariable String sessionId,
            @RequestParam(required = false) Long from,
            @RequestParam(required = false) Long to) {
        return ResponseEntity.ok(chatService.getEvents(sessionId, from, to));
    }
}
