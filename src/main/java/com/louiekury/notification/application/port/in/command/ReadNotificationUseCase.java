package com.louiekury.notification.application.port.in.command;

import java.util.UUID;

import com.louiekury.notification.application.port.in.dto.NotificationResultDto;
import com.louiekury.notification.application.port.in.dto.ReadAllResultDto;

public interface ReadNotificationUseCase {

    NotificationResultDto readNotification(UUID recipientId, UUID notificationId);

    ReadAllResultDto readAll(UUID recipientId);
}
