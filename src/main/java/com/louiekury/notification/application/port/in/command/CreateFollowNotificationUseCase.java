package com.louiekury.notification.application.port.in.command;

import java.util.UUID;

public interface CreateFollowNotificationUseCase {

    Result create(UUID eventId, UUID actorUuid, UUID recipientUuid);

    enum Result {
        CREATED,
        ALREADY_EXISTS,
        SELF_FOLLOW
    }
}
