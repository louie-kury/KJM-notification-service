package com.louiekury.notification;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.WebApplicationType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfEnvironmentVariable(named = "NOTIFICATION_TEST_KAFKA_BOOTSTRAP_SERVERS", matches = ".+")
class CommentLikeKafkaMysqlIntegrationTest extends KafkaMysqlFixture {

    CommentLikeKafkaMysqlIntegrationTest() {
        super(EventKind.COMMENT_LIKE);
    }

    @Test
    @DisplayName("댓글과 대댓글 각각의 작성자에게만 저장과 커밋 후 SSE가 발생하고 재전달은 무시한다")
    void notifiesOnlyTheLikedCommentAuthor() throws Exception {
        start(WebApplicationType.SERVLET, 1_048_588);
        Event comment = event(false);
        Event replyAuthor = event(false);
        Event reply = new Event(replyAuthor.id(), comment.post(), replyAuthor.comment(), comment.actor(),
            replyAuthor.recipient());
        String postAuthor = UUID.randomUUID().toString();
        String origin = "http://127.0.0.1:" + application.getEnvironment().getRequiredProperty("local.server.port");
        Instant expiry = Instant.now().plusSeconds(55);

        try (var commentStream = SseTestStream.open(origin, comment.recipient(), expiry, null);
             var replyStream = SseTestStream.open(origin, reply.recipient(), expiry, null);
             var postStream = SseTestStream.open(origin, postAuthor, expiry, null);
             var actorStream = SseTestStream.open(origin, comment.actor(), expiry, null)) {
            awaitCommit(send(comment.key(), comment.json()));
            commentStream.assertChange();
            replyStream.assertQuiet();
            assertStoredLike(comment);

            awaitCommit(send(reply.key(), reply.json()));
            replyStream.assertChange();
            assertStoredLike(reply);

            awaitCommit(send(comment.key(), comment.json()));
            awaitCommit(send(reply.key(), reply.json()));
            assertStoredLike(comment);
            assertStoredLike(reply);
            assertEquals(0, database.unreadCount(postAuthor));
            assertEquals(0, database.unreadCount(comment.actor()));
            assertEquals(0L, dltEndOffset());
            commentStream.assertQuiet();
            replyStream.assertQuiet();
            postStream.assertQuiet();
            actorStream.assertQuiet();
        }
    }

    @Test
    @DisplayName("유효한 미지원 유형은 건너뛰고 키가 잘못된 확정 이벤트는 원문을 DLT에 남긴다")
    void skipsUnsupportedTypeAndDeadLettersInvalidKey() throws Exception {
        start(1_048_588);
        Event event = event(false);
        String unsupported = event.json().replace("comment.comment-like.confirmed", "comment.comment-like.cancelled");

        awaitCommit(send(event.key(), unsupported));
        assertEquals(0L, dltEndOffset());
        assertTrue(notifications(event).isEmpty());
        assertEquals(0, receiptCount(event));

        var invalid = send(event.post(), event.json());
        assertDltRecord(invalid, event.post(), event.json());
        awaitCommit(invalid);
        assertTrue(notifications(event).isEmpty());
        assertEquals(0, receiptCount(event));
    }

    private void assertStoredLike(Event event) throws Exception {
        var notification = onlyNotification(event);
        assertEquals("COMMENT_LIKE", notification.type());
        assertEquals(event.actor(), notification.actor());
        assertEquals(event.recipient(), notification.recipient());
        assertEquals("POST", notification.targetType());
        assertEquals(event.post(), notification.target());
        assertNull(notification.readAt());
        assertEquals(1, database.unreadCount(event.recipient()));
        assertEquals(1, receiptCount(event));
    }
}
