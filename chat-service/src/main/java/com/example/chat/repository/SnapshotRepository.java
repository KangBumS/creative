package com.example.chat.repository;

import com.example.chat.domain.Snapshot;
import com.example.chat.domain.Session;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface SnapshotRepository extends JpaRepository<Snapshot, String> {
    Optional<Snapshot> findTopBySessionOrderByEventSequenceDesc(Session session);
    List<Snapshot> findBySessionOrderBySnapshotTimeDesc(Session session);
}
