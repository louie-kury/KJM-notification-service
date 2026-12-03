package com.louiekury.notification.application.port.in.query;

import java.util.UUID;

import com.louiekury.notification.application.port.in.dto.NotificationPageResultDto;

public interface NotificationInboxQueryUseCase {

    NotificationPageResultDto getNotifications(UUID recipientId, int page, int size);

    long getUnreadCount(UUID recipientId);
}
