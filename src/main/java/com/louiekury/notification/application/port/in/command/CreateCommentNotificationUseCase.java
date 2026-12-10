package com.louiekury.notification.application.port.in.command;

import java.util.UUID;

public interface CreateCommentNotificationUseCase {

    Result create(UUID eventId, UUID postUuid, UUID commentAuthorUuid, UUID postAuthorUuid);

    enum Result {
        CREATED,
        ALREADY_EXISTS,
        SELF_COMMENT
    }
}
