package com.louiekury.notification.application.port.in.dto;

import java.time.OffsetDateTime;

import lombok.Getter;

@Getter
public final class NotificationResultDto {

    private final String notificationId;
    private final String type;
    private final String content;
    private final OffsetDateTime createdAt;
    private final OffsetDateTime readAt;
    private final String targetType;
    private final String targetId;

    public NotificationResultDto(
            String notificationId, String type, String content, OffsetDateTime createdAt,
            OffsetDateTime readAt, String targetType, String targetId) {
        this.notificationId = notificationId;
        this.type = type;
        this.content = content;
        this.createdAt = createdAt;
        this.readAt = readAt;
        this.targetType = targetType;
        this.targetId = targetId;
    }
}
