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
        if (!"comment.post-comment.created".equals(reader.requiredText(event, "eventType"))) {
            throw new InvalidCommentEventException("Unsupported eventType");
        }
        UUID eventId = requiredUuid(event, "eventId");
        reader.validateOccurredAt(reader.requiredText(event, "occurredAt"));
        JsonNode payload = event.path("payload");
        if (!payload.isObject() || !payload.has("parentCommentUuid")) {
            throw new InvalidCommentEventException("Payload with parentCommentUuid is required");
        }
        String commentUuid = reader.requiredText(payload, "commentUuid");
        if (!reader.parseUuid(commentUuid, "commentUuid").toString().equals(commentUuid)
            || !commentUuid.equals(reader.requiredText(event, "aggregateUuid"))
            || !Arrays.equals(key, commentUuid.getBytes(StandardCharsets.UTF_8))) {
            throw new InvalidCommentEventException("Kafka key, aggregateUuid and commentUuid must match");
        }
        boolean reply = !payload.path("parentCommentUuid").isNull();
        if (reply) {
            requiredUuid(payload, "parentCommentUuid");
        }
        return new CommentCreatedEvent(
            eventId,
            requiredUuid(payload, "postUuid"),
            requiredUuid(payload, "commentAuthorUuid"),
            requiredUuid(payload, reply ? "parentCommentAuthorUuid" : "postAuthorUuid"),
            reply
        );
    }

    private UUID requiredUuid(JsonNode object, String field) {
        return reader.parseUuid(reader.requiredText(object, field), field);
    }
}
