package com.louiekury.notification.adapter.out.mysql.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.Getter;

@Getter
@Entity
@Table(name = "notification")
public class NotificationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "uuid", nullable = false, unique = true, columnDefinition = "CHAR(36)")
    private String uuid;

    @Column(name = "recipient_uuid", nullable = false, columnDefinition = "CHAR(36)")
    private String recipientUuid;

    @Column(name = "actor_uuid", nullable = false, columnDefinition = "CHAR(36)")
    private String actorUuid;

    @Column(name = "event_id", nullable = false, columnDefinition = "CHAR(36)")
    private String eventId;

    @Column(name = "type", nullable = false, length = 30)
    private String type;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "content", nullable = false, length = 500)
    private String content;

    @Column(name = "target_type", length = 30)
    private String targetType;

    @Column(name = "target_uuid", columnDefinition = "CHAR(36)")
    private String targetUuid;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "read_at")
    private LocalDateTime readAt;

    protected NotificationEntity() {
    }

    public NotificationEntity(
        String uuid,
        String recipientUuid,
        String actorUuid,
        String eventId,
        String type,
        String title,
        String content,
        String targetType,
        String targetUuid,
        LocalDateTime createdAt,
        LocalDateTime readAt
    ) {
        this.uuid = uuid;
        this.recipientUuid = recipientUuid;
        this.actorUuid = actorUuid;
        this.eventId = eventId;
        this.type = type;
        this.title = title;
        this.content = content;
        this.targetType = targetType;
        this.targetUuid = targetUuid;
        this.createdAt = createdAt;
        this.readAt = readAt;
    }
}
