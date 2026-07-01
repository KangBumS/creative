package com.example.chat.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import org.hibernate.annotations.GenericGenerator;
import org.hibernate.annotations.Type;
import org.hibernate.type.descriptor.java.StringTypeDescriptor;

import java.time.LocalDateTime;

@Entity
@Table(name = "EVENTS", uniqueConstraints = {
        @UniqueConstraint(name = "UK_EVENTS_SESSION_SEQ", columnNames = {"SESSION_ID", "SEQUENCE_NUMBER"})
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
    private Session session;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "PARTICIPANT_ID")
    private Participant participant;

    @Column(name = "EVENT_TYPE", length = 50, nullable = false)
    private String eventType; // message, join, leave, disconnect, reconnect, edit_message etc.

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
}
