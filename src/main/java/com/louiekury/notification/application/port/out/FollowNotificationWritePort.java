package com.louiekury.notification.application.port.out;

import java.time.LocalDateTime;
import java.util.UUID;

public interface FollowNotificationWritePort {

    boolean insertFollowNotification(
        UUID notificationId,
        UUID recipientId,
        UUID actorId,
        UUID eventId,
        LocalDateTime createdAt
    );
}
