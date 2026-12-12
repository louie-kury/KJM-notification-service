package com.louiekury.notification.adapter.in.kafka;

import java.util.UUID;
import lombok.Getter;

@Getter
final class CommentCreatedEvent {

    private final UUID eventId;
    private final UUID postUuid;
    private final UUID commentAuthorUuid;
    private final UUID recipientUuid;
    private final boolean reply;

    CommentCreatedEvent(UUID eventId, UUID postUuid, UUID commentAuthorUuid, UUID recipientUuid, boolean reply) {
        this.eventId = eventId;
        this.postUuid = postUuid;
        this.commentAuthorUuid = commentAuthorUuid;
        this.recipientUuid = recipientUuid;
        this.reply = reply;
    }
}
