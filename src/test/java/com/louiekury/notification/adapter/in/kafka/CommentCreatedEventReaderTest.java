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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommentCreatedEventReaderTest {

    // KGB-comment-service PR #20, deploy/README.md의 격리 발행 레코드
    private static final String COMMENT_KEY = "ece27551-e513-4501-b4f3-c2862c3215de";
    private static final String REPLY_KEY = "ddcb61f9-8cd6-45e2-b58b-11b2a4fbd884";
    private static final String COMMENT = """
        {
          "eventId": "061d18ee-eb57-455f-8b4b-1b787e77968b",
          "payload": {
            "postUuid": "1c98dd78-2e25-404f-a512-c7870c8cb056",
            "commentUuid": "ece27551-e513-4501-b4f3-c2862c3215de",
            "postAuthorUuid": "d0873893-d913-40da-8b3c-79b75178d1cf",
            "commentAuthorUuid": "b72dbf29-e2d6-4b5e-8506-39425bc9f473",
            "parentCommentUuid": null
          },
          "eventType": "comment.post-comment.created",
          "occurredAt": "2026-12-11T09:22:09.966065Z",
          "aggregateUuid": "ece27551-e513-4501-b4f3-c2862c3215de"
        }
        """;
    private static final String REPLY = """
        {
          "eventId": "d2c9bd22-ec09-4781-b15d-eea96835443b",
          "payload": {
            "postUuid": "1c98dd78-2e25-404f-a512-c7870c8cb056",
            "commentUuid": "ddcb61f9-8cd6-45e2-b58b-11b2a4fbd884",
            "commentAuthorUuid": "1df85ded-7717-45ee-8986-d126aef9308c",
            "parentCommentUuid": "ece27551-e513-4501-b4f3-c2862c3215de",
            "parentCommentAuthorUuid": "b72dbf29-e2d6-4b5e-8506-39425bc9f473"
          },
          "eventType": "comment.post-comment.created",
          "occurredAt": "2026-12-11T09:22:10.082339Z",
          "aggregateUuid": "ddcb61f9-8cd6-45e2-b58b-11b2a4fbd884"
        }
        """;

    private final CommentCreatedEventReader reader = new CommentCreatedEventReader(JsonMapper.builder().build());

    @Test
    @DisplayName("생산자 발행 예시에서 게시글 작성자와 직계 부모 작성자를 구분한다")
    void readsProducerRecords() {
        var comment = reader.read(utf8(COMMENT_KEY), utf8(COMMENT));
        var reply = reader.read(utf8(REPLY_KEY), utf8(REPLY));

        assertFalse(comment.isReply());
        assertEquals(UUID.fromString("061d18ee-eb57-455f-8b4b-1b787e77968b"), comment.getEventId());
        assertEquals(UUID.fromString("1c98dd78-2e25-404f-a512-c7870c8cb056"), comment.getPostUuid());
        assertEquals(UUID.fromString("b72dbf29-e2d6-4b5e-8506-39425bc9f473"), comment.getCommentAuthorUuid());
        assertEquals(UUID.fromString("d0873893-d913-40da-8b3c-79b75178d1cf"), comment.getRecipientUuid());
        assertTrue(reply.isReply());
        assertEquals(UUID.fromString("d2c9bd22-ec09-4781-b15d-eea96835443b"), reply.getEventId());
        assertEquals(comment.getPostUuid(), reply.getPostUuid());
        assertEquals(UUID.fromString("1df85ded-7717-45ee-8986-d126aef9308c"), reply.getCommentAuthorUuid());
        assertEquals(comment.getCommentAuthorUuid(), reply.getRecipientUuid());
    }

    @ParameterizedTest
    @ValueSource(strings = {"eventId", "eventType", "payload", "postUuid", "commentUuid", "postAuthorUuid",
        "commentAuthorUuid", "parentCommentUuid", "occurredAt", "aggregateUuid"})
    @DisplayName("부모 필드를 포함한 최상위 댓글 필수 항목이 누락되면 거부한다")
    void rejectsMissingFields(String field) {
        rejects(COMMENT_KEY, COMMENT.replace("\"" + field + "\"", "\"other\""));
    }

    @ParameterizedTest
    @ValueSource(strings = {"eventId", "postUuid", "commentUuid", "commentAuthorUuid",
        "parentCommentUuid", "parentCommentAuthorUuid", "aggregateUuid"})
    @DisplayName("답글 UUID가 잘못되거나 null이면 거부한다")
    void rejectsInvalidReplyUuids(String field) {
        String pattern = "\"" + field + "\": \"[^\"]+\"";
        rejects(REPLY_KEY, REPLY.replaceFirst(pattern, "\"" + field + "\": \"1-2-3-4-5\""));
        rejects(REPLY_KEY, REPLY.replaceFirst(pattern, "\"" + field + "\": null"));
    }

    @Test
    @DisplayName("키·집계 UUID·댓글 UUID가 일치하는 정규 소문자 UUID여야 한다")
    void rejectsInvalidKeysAndIdentifiers() {
        rejects(REPLY_KEY, COMMENT);
        rejects(COMMENT_KEY, COMMENT.replaceFirst(COMMENT_KEY, REPLY_KEY));
        rejects(COMMENT_KEY, COMMENT.replace("aggregateUuid\": \"" + COMMENT_KEY, "aggregateUuid\": \"" + REPLY_KEY));
        for (String key : new String[]{COMMENT_KEY.toUpperCase(Locale.ROOT), "invalid"}) {
            rejects(key, COMMENT.replace(COMMENT_KEY, key));
        }
        assertThrows(InvalidCommentEventException.class, () -> reader.read(null, utf8(COMMENT)));
    }

    @Test
    @DisplayName("수신자와 시각, 유형, UTF-8 및 JSON 형식 오류를 거부한다")
    void rejectsMalformedRecords() {
        rejects(COMMENT_KEY, COMMENT.replace("d0873893-d913-40da-8b3c-79b75178d1cf", "bad"));
        rejects(REPLY_KEY, REPLY.replace("parentCommentAuthorUuid", "postAuthorUuid"));
        rejects(COMMENT_KEY, COMMENT.replace("966065Z", "966065"));
        rejects(COMMENT_KEY, COMMENT.replace("comment.post-comment.created", "COMMENT_CREATED"));
        rejects(COMMENT_KEY, COMMENT.replace("\"payload\":", "\"payload\":[], \"other\":"));
        rejects(
            COMMENT_KEY,
            COMMENT.replace("\"parentCommentUuid\": null", "\"parentCommentUuid\": null, \"parentCommentUuid\": null")
        );
        rejects(COMMENT_KEY, COMMENT + "{}");
        assertThrows(InvalidCommentEventException.class, () -> reader.read(utf8(COMMENT_KEY), new byte[]{-1}));
    }

    private void rejects(String key, String json) {
        assertThrows(InvalidCommentEventException.class, () -> reader.read(utf8(key), utf8(json)));
    }

    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
