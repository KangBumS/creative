package com.example.chat.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import org.hibernate.annotations.GenericGenerator;

import java.time.LocalDateTime;

@Entity
@Table(name = "PARTICIPANTS")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class Participant {

    @Id
    @GeneratedValue(generator = "uuid")
    @GenericGenerator(name = "uuid", strategy = "org.hibernate.id.UUIDGenerator")
    @Column(name = "PARTICIPANT_ID", length = 36, nullable = false)
    private String participantId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "SESSION_ID", nullable = false)
    private Session session;

    @Column(name = "USER_ID", length = 36, nullable = false)
    private String userId;

    @Column(name = "JOIN_TIME", nullable = false)
    private LocalDateTime joinTime;

    @Column(name = "LEAVE_TIME")
    private LocalDateTime leaveTime;

    @Column(name = "STATUS", length = 20, nullable = false)
    private String status; // ONLINE, OFFLINE
}
