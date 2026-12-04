package com.louiekury.notification.adapter.in.kafka;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CommentCreatedEventReaderTest {

    private static final String EVENT = "91bc0662-968e-46de-b66e-359ae1bc9e72";
    private static final String POST = "0bd1e004-d455-4977-826f-3dfe31f56a18";
    private static final String ACTOR = "7bc53a13-1847-4aaa-9777-810fab250b80";
    private static final String RECIPIENT = "4e7889a8-2951-4059-93c4-361bebb59566";
    private static final String PAYLOAD = """
        {
          "eventType": "COMMENT_CREATED",
          "schemaVersion": 1,
          "eventId": "%s",
          "occurredAt": "2026-12-04T09:00:00+09:00",
          "postUuid": "%s",
          "commentUuid": "13b7b7c7-1bc5-49ed-8bf5-651099232fe1",
          "commentAuthorUuid": "%s",
          "postAuthorUuid": "%s"
        }
        """.formatted(EVENT, POST, ACTOR, RECIPIENT);

    private final CommentCreatedEventReader reader = new CommentCreatedEventReader(JsonMapper.builder().build());

    @Test
    @DisplayName("댓글 등록 v1의 이벤트 ID와 게시글·작성자·수신자 UUID를 읽는다")
    void readsV1CommentIdentifiers() {
        var event = reader.read(utf8(POST), utf8(PAYLOAD));

        assertEquals(UUID.fromString(EVENT), event.eventId());
        assertEquals(UUID.fromString(POST), event.postUuid());
        assertEquals(UUID.fromString(ACTOR), event.commentAuthorUuid());
        assertEquals(UUID.fromString(RECIPIENT), event.postAuthorUuid());
    }

    @Test
    @DisplayName("메시지 키가 본문의 게시글 UUID와 다르면 거부한다")
    void rejectsDifferentPostKey() {
        assertThrows(InvalidCommentEventException.class, () -> reader.read(utf8(ACTOR), utf8(PAYLOAD)));
    }

    @Test
    @DisplayName("키와 본문이 같아도 대문자 게시글 UUID는 거부한다")
    void rejectsUppercasePostUuidInKeyAndPayload() {
        String uppercasePost = POST.toUpperCase(Locale.ROOT);
        String payload = PAYLOAD.replace(POST, uppercasePost);

        assertThrows(InvalidCommentEventException.class, () -> reader.read(utf8(uppercasePost), utf8(payload)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2", "\"1\"", "null", "1.0"})
    @DisplayName("지원하지 않는 값이나 정수가 아닌 이벤트 버전을 거부한다")
    void rejectsUnsupportedOrNonIntegerVersion(String version) {
        String payload = PAYLOAD.replace("\"schemaVersion\": 1", "\"schemaVersion\": " + version);

        assertThrows(InvalidCommentEventException.class, () -> reader.read(utf8(POST), utf8(payload)));
    }

    @Test
    @DisplayName("필수 식별자 누락, UUID 형식 오류와 오프셋 없는 시각을 거부한다")
    void rejectsMalformedRequiredFields() {
        String missingRecipient = PAYLOAD.replace(",\n  \"postAuthorUuid\": \"" + RECIPIENT + "\"", "");
        String invalidEventId = PAYLOAD.replace(EVENT, "invalid");
        String localTimestamp = PAYLOAD.replace("+09:00", "");

        for (String payload : new String[]{missingRecipient, invalidEventId, localTimestamp}) {
            assertThrows(InvalidCommentEventException.class, () -> reader.read(utf8(POST), utf8(payload)));
        }
    }

    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
