package com.louiekury.notification.adapter.in.kafka;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.louiekury.notification.application.port.in.dto.CreateLikeNotificationDto;
import com.louiekury.notification.application.port.in.dto.CreateLikeNotificationDto.Kind;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
final class LikeEventReader {

    private final KafkaEventReader reader;

    LikeEventReader(JsonMapper mapper) {
        this.reader = new KafkaEventReader(mapper, InvalidLikeEventException::new);
    }

    Optional<CreateLikeNotificationDto> readPostLike(byte[] key, byte[] value) {
        return read(key, value, "board.post-like.confirmed", Kind.POST_LIKE);
    }

    Optional<CreateLikeNotificationDto> readCommentLike(byte[] key, byte[] value) {
        return read(key, value, "comment.comment-like.confirmed", Kind.COMMENT_LIKE);
    }

    private Optional<CreateLikeNotificationDto> read(byte[] key, byte[] value, String expectedType, Kind kind) {
        JsonNode event = reader.readObject(value);
        String eventType = reader.requiredText(event, "eventType");
        UUID eventId = reader.parseUuid(reader.requiredText(event, "eventId"), "eventId");
        String occurredAt = reader.requiredText(event, "occurredAt");
        reader.validateOccurredAt(occurredAt);
        if (!occurredAt.endsWith("Z")) {
            throw new InvalidLikeEventException("occurredAt must be a UTC timestamp ending in Z");
        }

        String aggregate = reader.requiredText(event, "aggregateUuid");
        UUID aggregateUuid = reader.parseUuid(aggregate, "aggregateUuid");
        if (!aggregateUuid.toString().equals(aggregate)
                || !Arrays.equals(key, aggregate.getBytes(StandardCharsets.UTF_8))) {
            throw new InvalidLikeEventException("Kafka key and aggregateUuid must match");
        }

        JsonNode payload = event.path("payload");
        if (!payload.isObject()) {
            throw new InvalidLikeEventException("payload must be a JSON object");
        }
        if (!expectedType.equals(eventType)) {
            return Optional.empty();
        }

        UUID actorUuid = reader.parseUuid(reader.requiredText(payload, "actorUuid"), "actorUuid");
        UUID authorUuid = reader.parseUuid(reader.requiredText(payload, "authorUuid"), "authorUuid");
        UUID postUuid = kind == Kind.POST_LIKE
            ? aggregateUuid
            : reader.parseUuid(reader.requiredText(payload, "postUuid"), "postUuid");
        return Optional.of(new CreateLikeNotificationDto(eventId, actorUuid, authorUuid, postUuid, kind));
    }
}
