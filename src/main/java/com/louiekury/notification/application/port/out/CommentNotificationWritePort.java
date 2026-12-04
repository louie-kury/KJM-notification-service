package com.louiekury.notification.application.port.out;

import java.time.LocalDateTime;
import java.util.UUID;

public interface CommentNotificationWritePort {

    boolean insertCommentNotification(
            UUID notificationId, UUID recipientId, UUID actorId, UUID eventId, UUID postId, LocalDateTime createdAt);
}
