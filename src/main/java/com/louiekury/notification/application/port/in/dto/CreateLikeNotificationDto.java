package com.louiekury.notification.application.port.in.dto;

import java.util.UUID;
import lombok.Getter;

@Getter
public final class CreateLikeNotificationDto {

    private final UUID eventId;
    private final UUID actorUuid;
    private final UUID recipientUuid;
    private final UUID postUuid;
    private final Kind kind;

    public CreateLikeNotificationDto(UUID eventId, UUID actorUuid, UUID recipientUuid, UUID postUuid, Kind kind) {
        this.eventId = eventId;
        this.actorUuid = actorUuid;
        this.recipientUuid = recipientUuid;
        this.postUuid = postUuid;
        this.kind = kind;
    }

    public enum Kind {
        POST_LIKE,
        COMMENT_LIKE
    }
}
