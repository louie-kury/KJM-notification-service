package com.louiekury.notification.application.port.out;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.louiekury.notification.application.port.in.dto.NotificationResultDto;

public interface NotificationRepositoryPort {

    List<NotificationResultDto> findPage(UUID recipientId, long offset, int size);

    long countNotifications(UUID recipientId);

    long countUnread(UUID recipientId);

    Optional<NotificationResultDto> findNotification(UUID recipientId, UUID notificationId);

    void markRead(UUID recipientId, UUID notificationId, LocalDateTime readAt);

    List<Long> findUnreadIds(UUID recipientId);

    int markRead(UUID recipientId, List<Long> ids, LocalDateTime readAt);
}
