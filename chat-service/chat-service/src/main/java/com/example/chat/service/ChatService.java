package com.example.chat.service;

import com.example.chat.domain.Event;
import com.example.chat.domain.Participant;
import com.example.chat.domain.Session;
import com.example.chat.domain.Snapshot;
import com.example.chat.dto.EventMessageRequest;
import com.example.chat.dto.EventMessageResponse;
import com.example.chat.dto.SessionCreateRequest;
import com.example.chat.dto.SessionCreateResponse;
import com.example.chat.dto.SessionRestoreResponse;
import com.example.chat.repository.EventRepository;
import com.example.chat.repository.ParticipantRepository;
import com.example.chat.repository.SessionRepository;
import com.example.chat.repository.SnapshotRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ChatService {

    private final SessionRepository sessionRepository;
    private final ParticipantRepository participantRepository;
    private final EventRepository eventRepository;
    private final SnapshotRepository snapshotRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final ObjectMapper objectMapper;

    @Transactional
    public SessionCreateResponse createSession(SessionCreateRequest request) {
        Session session = new Session();
        session.setCreatedBy(request.getCreatedBy() == null ? "system" : request.getCreatedBy());
        session = sessionRepository.save(session);

        if (request.getInitialParticipantUserId() != null && !request.getInitialParticipantUserId().isBlank()) {
            upsertParticipant(session, request.getInitialParticipantUserId(), "ONLINE");
            appendEvent(session.getSessionId(), eventRequest(
                    "join",
                    request.getInitialParticipantUserId(),
                    "session-created-" + request.getInitialParticipantUserId()
            ));
        }

        SessionCreateResponse response = new SessionCreateResponse();
        response.setSessionId(session.getSessionId());
        response.setCreatedAt(session.getCreatedAt());
        return response;
    }

    @Transactional
    public EventMessageResponse join(String sessionId, String userId) {
        Session session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new IllegalArgumentException("Session not found"));
        Participant participant = upsertParticipant(session, userId, "ONLINE");
        EventMessageRequest request = eventRequest("join", userId, "join-" + userId + "-" + UUID.randomUUID());
        request.setParticipantId(participant.getParticipantId());
        return appendEvent(sessionId, request);
    }

    @Transactional
    public EventMessageResponse leave(String sessionId, String userId) {
        Participant participant = participantRepository.findBySession_SessionIdAndUserId(sessionId, userId)
                .orElseThrow(() -> new IllegalArgumentException("Participant not found"));
        participant.setStatus("OFFLINE");
        participant.setLeaveTime(LocalDateTime.now());
        EventMessageRequest request = eventRequest("leave", userId, "leave-" + userId + "-" + UUID.randomUUID());
        request.setParticipantId(participant.getParticipantId());
        return appendEvent(sessionId, request);
    }

    @Transactional
    public EventMessageResponse appendEvent(String sessionId, EventMessageRequest request) {
        Session lockedSession = sessionRepository.findLockedById(sessionId)
                .orElseThrow(() -> new IllegalArgumentException("Session not found"));
        String clientEventId = normalizeClientEventId(request);

        Event existing = eventRepository.findBySessionAndClientEventId(lockedSession, clientEventId).orElse(null);
        if (existing != null) {
            EventMessageResponse duplicate = toResponse(existing);
            duplicate.setDuplicate(true);
            return duplicate;
        }

        Participant participant = resolveParticipant(lockedSession, request);
        Long nextSequence = eventRepository.findTopBySessionOrderBySequenceNumberDesc(lockedSession)
                .map(Event::getSequenceNumber)
                .orElse(0L) + 1L;

        Event event = new Event();
        event.setSession(lockedSession);
        event.setParticipant(participant);
        event.setEventType(normalizeEventType(request.getEventType()));
        event.setClientEventId(clientEventId);
        event.setPayload(buildPayload(event.getEventType(), request));
        event.setClientTimestamp(request.getClientTimestamp());
        event.setSequenceNumber(nextSequence);
        event.setIsProcessed("Y");
        event = eventRepository.save(event);

        applyPresence(event);
        EventMessageResponse response = toResponse(event);
        messagingTemplate.convertAndSend("/topic/sessions/" + sessionId, response);
        return response;
    }

    @Transactional
    public void endSession(String sessionId) {
        Session session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new IllegalArgumentException("Session not found"));
        session.setEndTime(LocalDateTime.now());
        session.setStatus("COMPLETED");
    }

    @Transactional(readOnly = true)
    public List<Session> listSessions(String status, String userId) {
        List<Session> sessions = sessionRepository.findAll();
        return sessions.stream()
                .filter(session -> status == null || status.equals(session.getStatus()))
                .filter(session -> userId == null || participantRepository
                        .findBySession_SessionIdAndUserId(session.getSessionId(), userId).isPresent())
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Event> getEvents(String sessionId, Long from, Long to) {
        Session session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new IllegalArgumentException("Session not found"));
        if (from != null && to != null) {
            return eventRepository.findBySessionAndSequenceNumberBetweenOrderBySequenceNumberAsc(session, from, to);
        }
        if (from != null) {
            return eventRepository.findBySessionAndSequenceNumberGreaterThanOrderBySequenceNumberAsc(session, from - 1);
        }
        return eventRepository.findBySessionOrderBySequenceNumberAsc(session);
    }

    @Transactional(readOnly = true)
    public SessionRestoreResponse restore(String sessionId, LocalDateTime at) {
        Session session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new IllegalArgumentException("Session not found"));
        LocalDateTime restorePoint = at == null ? LocalDateTime.now() : at;
        List<Event> events = eventRepository.findBySessionAndCreatedAtLessThanEqualOrderBySequenceNumberAsc(session, restorePoint);

        Map<String, SessionRestoreResponse.ParticipantInfo> participants = new LinkedHashMap<>();
        List<EventMessageResponse> messages = new ArrayList<>();
        long sequence = 0L;

        for (Event event : events) {
            sequence = event.getSequenceNumber();
            String userId = event.getParticipant() == null ? null : event.getParticipant().getUserId();
            if (event.getParticipant() != null && userId != null) {
                SessionRestoreResponse.ParticipantInfo info = participants.computeIfAbsent(userId, ignored -> {
                    SessionRestoreResponse.ParticipantInfo created = new SessionRestoreResponse.ParticipantInfo();
                    created.setParticipantId(event.getParticipant().getParticipantId());
                    created.setUserId(userId);
                    return created;
                });
                if ("join".equals(event.getEventType()) || "reconnect".equals(event.getEventType())) {
                    info.setStatus("ONLINE");
                    info.setJoinTime(event.getCreatedAt());
                }
                if ("leave".equals(event.getEventType()) || "disconnect".equals(event.getEventType())) {
                    info.setStatus("OFFLINE");
                    info.setLeaveTime(event.getCreatedAt());
                }
            }
            if ("message".equals(event.getEventType())) {
                messages.add(toResponse(event));
            }
        }

        SessionRestoreResponse response = new SessionRestoreResponse();
        response.setSessionId(sessionId);
        response.setRestorePoint(restorePoint);
        response.setRestoredThroughSequence(sequence);
        response.setEvents(messages);
        response.setParticipants(new ArrayList<>(participants.values()));
        return response;
    }

    @Transactional
    public Snapshot createSnapshot(String sessionId) {
        SessionRestoreResponse state = restore(sessionId, LocalDateTime.now());
        Session session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new IllegalArgumentException("Session not found"));

        Snapshot snapshot = new Snapshot();
        snapshot.setSession(session);
        snapshot.setSnapshotTime(LocalDateTime.now());
        snapshot.setEventSequence(state.getRestoredThroughSequence());
        snapshot.setStatePayload(writeJson(state));
        return snapshotRepository.save(snapshot);
    }

    private Participant upsertParticipant(Session session, String userId, String status) {
        Participant participant = participantRepository.findBySession_SessionIdAndUserId(session.getSessionId(), userId)
                .orElseGet(Participant::new);
        participant.setSession(session);
        participant.setUserId(userId);
        participant.setStatus(status);
        if ("OFFLINE".equals(status)) {
            participant.setLeaveTime(LocalDateTime.now());
        } else {
            participant.setLeaveTime(null);
        }
        return participantRepository.save(participant);
    }

    private Participant resolveParticipant(Session session, EventMessageRequest request) {
        if (request.getParticipantId() != null) {
            return participantRepository.findById(request.getParticipantId())
                    .orElseThrow(() -> new IllegalArgumentException("Participant not found"));
        }
        if (request.getUserId() != null) {
            return upsertParticipant(session, request.getUserId(), "ONLINE");
        }
        return null;
    }

    private void applyPresence(Event event) {
        if (event.getParticipant() == null) {
            return;
        }
        if ("join".equals(event.getEventType()) || "reconnect".equals(event.getEventType())) {
            event.getParticipant().setStatus("ONLINE");
        }
        if ("leave".equals(event.getEventType()) || "disconnect".equals(event.getEventType())) {
            event.getParticipant().setStatus("OFFLINE");
            event.getParticipant().setLeaveTime(event.getCreatedAt());
        }
    }

    private EventMessageResponse toResponse(Event event) {
        EventMessageResponse response = new EventMessageResponse();
        response.setEventId(event.getEventId());
        response.setClientEventId(event.getClientEventId());
        response.setSequenceNumber(event.getSequenceNumber());
        response.setTimestamp(event.getCreatedAt());
        response.setType(EventMessageResponse.EventType.valueOf(event.getEventType().toUpperCase()));
        if (event.getParticipant() != null) {
            response.setParticipantId(event.getParticipant().getParticipantId());
            response.setUserId(event.getParticipant().getUserId());
        }
        response.setContent(readContent(event.getPayload()));
        return response;
    }

    private EventMessageRequest eventRequest(String type, String userId, String clientEventId) {
        EventMessageRequest request = new EventMessageRequest();
        request.setEventType(type);
        request.setUserId(userId);
        request.setClientEventId(clientEventId);
        request.setClientTimestamp(LocalDateTime.now());
        return request;
    }

    private String normalizeClientEventId(EventMessageRequest request) {
        if (request.getClientEventId() != null && !request.getClientEventId().isBlank()) {
            return request.getClientEventId();
        }
        return UUID.randomUUID().toString();
    }

    private String normalizeEventType(String eventType) {
        if (eventType == null || eventType.isBlank()) {
            return "message";
        }
        return eventType.trim().toLowerCase();
    }

    private String buildPayload(String eventType, EventMessageRequest request) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("type", eventType);
        if (request.getMessageContent() != null) {
            node.put("content", request.getMessageContent());
        }
        if (request.getPayload() != null && !request.getPayload().isBlank()) {
            node.put("raw", request.getPayload());
        }
        return node.toString();
    }

    private String readContent(String payload) {
        try {
            JsonNode node = objectMapper.readTree(payload);
            JsonNode content = node.get("content");
            return content == null ? null : content.asText();
        } catch (Exception ignored) {
            return payload;
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize snapshot", ex);
        }
    }
}
