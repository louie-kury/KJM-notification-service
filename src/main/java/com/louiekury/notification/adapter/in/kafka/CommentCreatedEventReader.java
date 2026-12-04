package com.louiekury.notification.adapter.in.kafka;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.UUID;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

final class CommentCreatedEventReader {

    private final ObjectReader reader;

    CommentCreatedEventReader(JsonMapper mapper) {
        this.reader = mapper.reader()
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(StreamReadFeature.STRICT_DUPLICATE_DETECTION);
    }

    CommentCreatedEvent read(byte[] key, byte[] value) {
        JsonNode event = readObject(value);
        if (!"COMMENT_CREATED".equals(requiredText(event, "eventType"))) {
            throw new InvalidCommentEventException("Unsupported eventType");
        }
        JsonNode version = event.path("schemaVersion");
        if (!version.isIntegralNumber() || !version.canConvertToInt() || version.intValue() != 1) {
            throw new InvalidCommentEventException("Unsupported schemaVersion");
        }
        if (event.hasNonNull("parentCommentUuid")) {
            throw new InvalidCommentEventException("Only top-level comments are supported");
        }
        UUID eventId = parseUuid(requiredText(event, "eventId"), "eventId");
        String postUuidText = requiredText(event, "postUuid");
        UUID postUuid = parseUuid(postUuidText, "postUuid");
        String canonicalPostUuid = postUuid.toString();
        if (!canonicalPostUuid.equals(postUuidText)
                || !Arrays.equals(key, canonicalPostUuid.getBytes(StandardCharsets.UTF_8))) {
            throw new InvalidCommentEventException("Kafka key and postUuid must use the same canonical UUID");
        }
        parseUuid(requiredText(event, "commentUuid"), "commentUuid");
        validateOccurredAt(requiredText(event, "occurredAt"));
        return new CommentCreatedEvent(eventId, postUuid,
                parseUuid(requiredText(event, "commentAuthorUuid"), "commentAuthorUuid"),
                parseUuid(requiredText(event, "postAuthorUuid"), "postAuthorUuid"));
    }

    private JsonNode readObject(byte[] value) {
        if (value == null) {
            throw new InvalidCommentEventException("Event body is required");
        }
        try {
            String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(value)).toString();
            JsonNode event = reader.readTree(json);
            if (event == null || !event.isObject()) {
                throw new InvalidCommentEventException("Event must be a JSON object");
            }
            return event;
        } catch (CharacterCodingException | JacksonException exception) {
            throw new InvalidCommentEventException("Invalid UTF-8 JSON event");
        }
    }

    private static String requiredText(JsonNode event, String field) {
        JsonNode value = event.path(field);
        if (!value.isString() || value.stringValue().isBlank()) {
            throw new InvalidCommentEventException("Required string field " + field);
        }
        return value.stringValue();
    }

    private static UUID parseUuid(String value, String field) {
        try {
            UUID id = UUID.fromString(value);
            if (id.toString().equalsIgnoreCase(value)) {
                return id;
            }
        } catch (IllegalArgumentException exception) {
            throw new InvalidCommentEventException("Invalid UUID field " + field);
        }
        throw new InvalidCommentEventException("Invalid UUID field " + field);
    }

    private static void validateOccurredAt(String value) {
        try {
            OffsetDateTime.parse(value);
        } catch (DateTimeParseException exception) {
            throw new InvalidCommentEventException("Invalid offset timestamp field occurredAt");
        }
    }
}
