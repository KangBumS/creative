package com.example.chat.repository;

import com.example.chat.domain.Event;
import com.example.chat.domain.Session;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface EventRepository extends JpaRepository<Event, String> {
    List<Event> findBySessionOrderBySequenceNumberAsc(Session session);
    List<Event> findBySessionAndSequenceNumberGreaterThanOrderBySequenceNumberAsc(Session session, Long sequenceNumber);
    List<Event> findBySessionAndSequenceNumberBetweenOrderBySequenceNumberAsc(Session session, Long from, Long to);
    Optional<Event> findTopBySessionOrderBySequenceNumberDesc(Session session);
    Optional<Event> findBySessionAndClientEventId(Session session, String clientEventId);
    List<Event> findBySessionAndCreatedAtLessThanEqualOrderBySequenceNumberAsc(Session session, LocalDateTime createdAt);
}
