package com.louiekury.notification.adapter.in.kafka;

import java.util.UUID;

final class FollowEvent {

    private final UUID eventId;
    private final UUID followerUuid;
    private final UUID followingUuid;
    private final boolean followed;

    FollowEvent(UUID eventId, UUID followerUuid, UUID followingUuid, boolean followed) {
        this.eventId = eventId;
        this.followerUuid = followerUuid;
        this.followingUuid = followingUuid;
        this.followed = followed;
    }

    UUID eventId() {
        return eventId;
    }

    UUID followerUuid() {
        return followerUuid;
    }

    UUID followingUuid() {
        return followingUuid;
    }

    boolean followed() {
        return followed;
    }
}
