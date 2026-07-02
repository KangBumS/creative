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
@Table(name = "SNAPSHOTS", uniqueConstraints = {
        @UniqueConstraint(name = "UK_SNAPSHOTS_SESSION_SEQ", columnNames = {"SESSION_ID", "EVENT_SEQUENCE"})
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class Snapshot {

    @Id
    @GeneratedValue(generator = "uuid")
    @GenericGenerator(name = "uuid", strategy = "org.hibernate.id.UUIDGenerator")
    @Column(name = "SNAPSHOT_ID", length = 36, nullable = false)
    private String snapshotId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "SESSION_ID", nullable = false)
    @JsonIgnore
    private Session session;

    @Column(name = "SNAPSHOT_TIME", nullable = false)
    private LocalDateTime snapshotTime;

    @Column(name = "EVENT_SEQUENCE", nullable = false)
    private Long eventSequence;

    @Lob // CLOB mapping
    @Column(name = "STATE_PAYLOAD", nullable = false)
    private String statePayload; // JSONB form recommended
}
