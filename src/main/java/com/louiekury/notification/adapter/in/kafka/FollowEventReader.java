package com.louiekury.notification.adapter.in.kafka;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class FollowEventReader {

    private final KafkaEventReader reader;

    FollowEventReader(JsonMapper mapper) {
        reader = new KafkaEventReader(mapper, InvalidFollowEventException::new);
    }

    FollowEvent read(byte[] key, byte[] value) {
        JsonNode event = reader.readObject(value);
        boolean followed = switch (reader.requiredText(event, "eventType")) {
            case "member.follow.followed" -> true;
            case "member.follow.unfollowed" -> false;
            default -> throw new InvalidFollowEventException("Unsupported eventType");
        };
        UUID eventId = reader.parseUuid(reader.requiredText(event, "eventId"), "eventId");
        reader.validateOccurredAt(reader.requiredText(event, "occurredAt"));
        JsonNode payload = event.path("payload");
        String follower = reader.requiredText(payload, "followerUuid");
        UUID followerUuid = reader.parseUuid(follower, "followerUuid");
        if (!followerUuid.toString().equals(follower)
            || !follower.equals(reader.requiredText(event, "aggregateUuid"))
            || !Arrays.equals(key, follower.getBytes(StandardCharsets.UTF_8))) {
            throw new InvalidFollowEventException("Kafka key, aggregateUuid and followerUuid must match");
        }
        UUID followingUuid = reader.parseUuid(reader.requiredText(payload, "followingUuid"), "followingUuid");
        return new FollowEvent(eventId, followerUuid, followingUuid, followed);
    }
}
