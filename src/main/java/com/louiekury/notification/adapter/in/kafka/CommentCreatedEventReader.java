package com.louiekury.notification.adapter.in.kafka;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class CommentCreatedEventReader {

    private final KafkaEventReader reader;

    CommentCreatedEventReader(JsonMapper mapper) {
        reader = new KafkaEventReader(mapper, InvalidCommentEventException::new);
    }

    CommentCreatedEvent read(byte[] key, byte[] value) {
        JsonNode event = reader.readObject(value);
        if (!"COMMENT_CREATED".equals(reader.requiredText(event, "eventType"))) {
            throw new InvalidCommentEventException("Unsupported eventType");
        }
        JsonNode version = event.path("schemaVersion");
        if (!version.isIntegralNumber() || !version.canConvertToInt() || version.intValue() != 1) {
            throw new InvalidCommentEventException("Unsupported schemaVersion");
        }
        if (event.hasNonNull("parentCommentUuid")) {
            throw new InvalidCommentEventException("Only top-level comments are supported");
        }
        UUID eventId = reader.parseUuid(reader.requiredText(event, "eventId"), "eventId");
        String postUuidText = reader.requiredText(event, "postUuid");
        UUID postUuid = reader.parseUuid(postUuidText, "postUuid");
        String canonicalPostUuid = postUuid.toString();
        if (!canonicalPostUuid.equals(postUuidText)
                || !Arrays.equals(key, canonicalPostUuid.getBytes(StandardCharsets.UTF_8))) {
            throw new InvalidCommentEventException("Kafka key and postUuid must use the same canonical UUID");
        }
        reader.parseUuid(reader.requiredText(event, "commentUuid"), "commentUuid");
        reader.validateOccurredAt(reader.requiredText(event, "occurredAt"));
        return new CommentCreatedEvent(
            eventId,
            postUuid,
            reader.parseUuid(reader.requiredText(event, "commentAuthorUuid"), "commentAuthorUuid"),
            reader.parseUuid(reader.requiredText(event, "postAuthorUuid"), "postAuthorUuid")
        );
    }
}
