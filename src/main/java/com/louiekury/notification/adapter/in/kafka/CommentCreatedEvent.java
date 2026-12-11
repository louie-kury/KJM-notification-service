package com.louiekury.notification.adapter.in.kafka;

import java.util.UUID;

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

    UUID eventId() {
        return eventId;
    }

    UUID postUuid() {
        return postUuid;
    }

    UUID commentAuthorUuid() {
        return commentAuthorUuid;
    }

    UUID recipientUuid() {
        return recipientUuid;
    }

    boolean reply() {
        return reply;
    }
}
