package com.example.chat.repository;

import com.example.chat.domain.Participant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ParticipantRepository extends JpaRepository<Participant, String> {
    List<Participant> findBySession_SessionId(String sessionId);
    Optional<Participant> findBySession_SessionIdAndUserId(String sessionId, String userId);
}
