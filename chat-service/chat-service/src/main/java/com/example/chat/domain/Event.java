package com.example.chat.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import org.hibernate.annotations.GenericGenerator;

import java.time.LocalDateTime;

@Entity
@Table(name = "EVENTS", uniqueConstraints = {
        @UniqueConstraint(name = "UK_EVENTS_SESSION_SEQ", columnNames = {"SESSION_ID", "SEQUENCE_NUMBER"}),
        @UniqueConstraint(name = "UK_EVENTS_SESSION_CLIENT", columnNames = {"SESSION_ID", "CLIENT_EVENT_ID"})
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class Event {

    @Id
    @GeneratedValue(generator = "uuid")
    @GenericGenerator(name = "uuid", strategy = "org.hibernate.id.UUIDGenerator")
    @Column(name = "EVENT_ID", length = 36, nullable = false)
    private String eventId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "SESSION_ID", nullable = false)
    @JsonIgnore
    private Session session;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "PARTICIPANT_ID")
    @JsonIgnore
    private Participant participant;

    @Column(name = "EVENT_TYPE", length = 50, nullable = false)
    private String eventType; // message, join, leave, disconnect, reconnect, edit_message etc.

    @Column(name = "CLIENT_EVENT_ID", length = 80, nullable = false)
    private String clientEventId;

    @Lob // CLOB mapping
    @Column(name = "PAYLOAD", nullable = false)
    private String payload; // JSONB form recommended

    @Column(name = "CREATED_AT", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "CLIENT_TIMESTAMP")
    private LocalDateTime clientTimestamp;

    @Column(name = "SEQUENCE_NUMBER", nullable = false)
    private Long sequenceNumber;

    @Column(name = "IS_PROCESSED", length = 1, nullable = false)
    private String isProcessed; // 'Y' or 'N'

    @PrePersist
    void prePersist() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
        if (isProcessed == null) {
            isProcessed = "N";
        }
    }
}
