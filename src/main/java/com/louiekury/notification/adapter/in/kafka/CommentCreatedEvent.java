package com.louiekury.notification.adapter.in.kafka;

import java.util.UUID;

final class CommentCreatedEvent {

    private final UUID eventId;
    private final UUID postUuid;
    private final UUID commentAuthorUuid;
    private final UUID postAuthorUuid;

    CommentCreatedEvent(UUID eventId, UUID postUuid, UUID commentAuthorUuid, UUID postAuthorUuid) {
        this.eventId = eventId;
        this.postUuid = postUuid;
        this.commentAuthorUuid = commentAuthorUuid;
        this.postAuthorUuid = postAuthorUuid;
    }

    UUID eventId() {
        return eventId;
    }

    UUID postUuid() {
        return postUuid;
    }

    UUID commentAuthorUuid() {
        return commentAuthorUuid;
    }

    UUID postAuthorUuid() {
        return postAuthorUuid;
    }
}
