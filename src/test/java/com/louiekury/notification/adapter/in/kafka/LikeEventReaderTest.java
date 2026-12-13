package com.louiekury.notification.adapter.in.kafka;

import com.louiekury.notification.application.port.in.dto.CreateLikeNotificationDto.Kind;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LikeEventReaderTest {

    private static final UUID EVENT = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID POST = UUID.fromString("20000000-0000-4000-8000-000000000001");
    private static final UUID ACTOR = UUID.fromString("30000000-0000-4000-8000-000000000001");
    private static final UUID AUTHOR = UUID.fromString("40000000-0000-4000-8000-000000000001");
    private static final UUID COMMENT = UUID.fromString("50000000-0000-4000-8000-000000000001");
    private static final String COMMENT_BODY = """
        {"eventId":"%s","eventType":"comment.comment-like.confirmed","aggregateUuid":"%s",
         "occurredAt":"2026-12-13T03:00:00Z","payload":{"actorUuid":"%s","authorUuid":"%s","postUuid":"%s"}}
        """.formatted(EVENT, COMMENT, ACTOR, AUTHOR, POST);
    private static final String BODY = """
        {"eventId":"%s","eventType":"board.post-like.confirmed","aggregateUuid":"%s",
         "occurredAt":"2026-12-13T03:00:00.000000Z","payload":{"actorUuid":"%s","authorUuid":"%s"}}
        """.formatted(EVENT, POST, ACTOR, AUTHOR);

    private final LikeEventReader reader = new LikeEventReader(JsonMapper.builder().build());

    @Test
    @DisplayName("확정 이벤트의 게시글, 좋아요 행위자, 작성자와 이벤트 ID를 구분한다")
    void readsThePublishedEnvelope() {
        var request = reader.readPostLike(POST.toString().getBytes(UTF_8), BODY.getBytes(UTF_8)).orElseThrow();

        assertEquals(EVENT, request.getEventId());
        assertEquals(POST, request.getPostUuid());
        assertEquals(ACTOR, request.getActorUuid());
        assertEquals(AUTHOR, request.getRecipientUuid());
        assertEquals(Kind.POST_LIKE, request.getKind());
    }

    @Test
    @DisplayName("댓글은 Kafka 키를 검증하고 알림 이동에는 원글 UUID를 사용한다")
    void readsCommentLikeWithTheOriginalPost() {
        byte[] value = COMMENT_BODY.getBytes(UTF_8);
        var request = reader.readCommentLike(COMMENT.toString().getBytes(UTF_8), value).orElseThrow();

        assertEquals(EVENT, request.getEventId());
        assertEquals(POST, request.getPostUuid());
        assertEquals(ACTOR, request.getActorUuid());
        assertEquals(AUTHOR, request.getRecipientUuid());
        assertEquals(Kind.COMMENT_LIKE, request.getKind());
        assertThrows(InvalidLikeEventException.class,
            () -> reader.readCommentLike(POST.toString().getBytes(UTF_8), value));
    }

    @Test
    @DisplayName("원글 UUID가 없거나 형식이 잘못된 댓글 좋아요 확정 이벤트를 거부한다")
    void rejectsCommentLikeWithoutValidOriginalPost() {
        byte[] key = COMMENT.toString().getBytes(UTF_8);
        assertThrows(InvalidLikeEventException.class,
            () -> reader.readCommentLike(key, COMMENT_BODY.replace("postUuid", "ignored").getBytes(UTF_8)));
        assertThrows(InvalidLikeEventException.class,
            () -> reader.readCommentLike(key, COMMENT_BODY.replace(POST.toString(), "1-1-1-1-1").getBytes(UTF_8)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"eventId", "aggregateUuid", "actorUuid", "authorUuid"})
    @DisplayName("필수 UUID가 없거나 표준 UUID 형식이 아니면 거부한다")
    void rejectsMissingAndMalformedIdentifiers(String field) {
        String prefix = "\"" + field + "\":\"";
        reject(BODY.replace(prefix, "\"ignored\":\""));
        reject(BODY.replaceFirst(prefix + "[^\"]+", prefix + "1-1-1-1-1"));
    }

    @Test
    @DisplayName("Kafka 키가 없거나 게시글 UUID와 다르면 거부한다")
    void rejectsMissingAndMismatchedKey() {
        byte[] body = BODY.getBytes(UTF_8);
        assertThrows(InvalidLikeEventException.class, () -> reader.readPostLike(null, body));
        assertThrows(InvalidLikeEventException.class,
            () -> reader.readPostLike(ACTOR.toString().getBytes(UTF_8), body));
    }

    @Test
    @DisplayName("지원하지 않는 유형의 유효한 엔벨로프는 건너뛴다")
    void ignoresUnsupportedType() {
        String unsupported = BODY.replace("board.post-like.confirmed", "board.post-like.cancelled");
        assertTrue(reader.readPostLike(POST.toString().getBytes(UTF_8), unsupported.getBytes(UTF_8)).isEmpty());
    }

    @Test
    @DisplayName("잘못된 발생 시각 또는 JSON 본문을 거부한다")
    void rejectsMalformedMessages() {
        reject(BODY.replace("2026-12-13T03:00:00.000000Z", "2026-12-13T03:00:00"));
        reject(BODY.replace("2026-12-13T03:00:00.000000Z", "2026-12-13T12:00:00+09:00"));
        reject(BODY + "{}");
    }

    private void reject(String body) {
        assertThrows(InvalidLikeEventException.class,
            () -> reader.readPostLike(POST.toString().getBytes(UTF_8), body.getBytes(UTF_8)));
    }
}
