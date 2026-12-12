package com.louiekury.notification.adapter.in.kafka;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.UUID;
import java.util.function.Function;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

final class KafkaEventReader {

    private final ObjectReader reader;
    private final Function<String, RuntimeException> invalid;

    KafkaEventReader(JsonMapper mapper, Function<String, RuntimeException> invalid) {
        this.invalid = invalid;
        this.reader = mapper.reader()
            .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .with(StreamReadFeature.STRICT_DUPLICATE_DETECTION);
    }

    JsonNode readObject(byte[] value) {
        if (value == null) {
            throw invalid.apply("Event body is required");
        }
        try {
            String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(value)).toString();
            JsonNode event = reader.readTree(json);
            if (event == null || !event.isObject()) {
                throw invalid.apply("Event must be a JSON object");
            }
            return event;
        } catch (CharacterCodingException | JacksonException exception) {
            throw invalid.apply("Invalid UTF-8 JSON event");
        }
    }

    String requiredText(JsonNode event, String field) {
        JsonNode value = event.path(field);
        if (!value.isString() || value.stringValue().isBlank()) {
            throw invalid.apply("Required string field " + field);
        }
        return value.stringValue();
    }

    UUID parseUuid(String value, String field) {
        try {
            UUID id = UUID.fromString(value);
            if (id.toString().equalsIgnoreCase(value)) {
                return id;
            }
        } catch (IllegalArgumentException exception) {
            throw invalid.apply("Invalid UUID field " + field);
        }
        throw invalid.apply("Invalid UUID field " + field);
    }

    void validateOccurredAt(String value) {
        try {
            OffsetDateTime.parse(value);
        } catch (DateTimeParseException exception) {
            throw invalid.apply("Invalid offset timestamp field occurredAt");
        }
    }
}
