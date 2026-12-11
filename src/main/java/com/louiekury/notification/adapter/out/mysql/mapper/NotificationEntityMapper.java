package com.louiekury.notification.adapter.out.mysql.mapper;

import com.louiekury.notification.adapter.out.mysql.entity.NotificationEntity;
import com.louiekury.notification.application.port.in.dto.NotificationResultDto;
import com.louiekury.notification.domain.model.Notification;
import java.time.ZoneOffset;

public final class NotificationEntityMapper {

    private NotificationEntityMapper() {
    }

    public static NotificationEntity toEntity(Notification notification) {
        var target = notification.getTarget();
        return new NotificationEntity(
            notification.getNotificationId().toString(),
            notification.getRecipientId().toString(),
            notification.getActorId().toString(),
            notification.getEventId().toString(),
            notification.getType().name(),
            notification.getTitle(),
            notification.getContent(),
            target.map(Notification.Target::getType).orElse(null),
            target.map(value -> value.getId().toString()).orElse(null),
            notification.getCreatedAt(),
            null
        );
    }

    public static NotificationResultDto toResult(NotificationEntity entity) {
        return new NotificationResultDto(
            entity.getUuid(),
            entity.getType(),
            entity.getContent(),
            entity.getCreatedAt().atOffset(ZoneOffset.UTC),
            entity.getReadAt() == null ? null : entity.getReadAt().atOffset(ZoneOffset.UTC),
            entity.getTargetType(),
            entity.getTargetUuid()
        );
    }
}
