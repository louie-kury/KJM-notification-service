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
class CommentKafkaMysqlIntegrationTest extends KafkaMysqlFixture {

    CommentKafkaMysqlIntegrationTest() {
        super(false);
    }

    @Test
    @DisplayName("최상위 댓글을 저장하고 재발행 소비가 끝나도 기존 알림과 읽음 시각을 유지한다")
    void savesCommentAndPreservesReadStateOnRedelivery() throws Exception {
        start(1_048_588);
        Event event = event(false);

        var first = send(event.key(), event.json());
        awaitCommit(first);
        var original = onlyNotification(event);
        assertEquals(event.recipient(), original.recipient());
        assertEquals(event.actor(), original.actor());
        assertEquals("COMMENT", original.type());
        assertEquals("POST", original.targetType());
        assertEquals(event.post(), original.target());
        assertNull(original.readAt());

        setRead(original.id());
        var duplicate = send(event.key(), event.json());
        assertTrue(duplicate.offset() > first.offset());
        awaitCommit(duplicate);
        var persisted = onlyNotification(event);
        assertEquals(original.id(), persisted.id());
        assertEquals(READ_AT, persisted.readAt());
    }

    @Test
    @DisplayName("자기 댓글은 저장을 건너뛰고 잘못된 JSON과 키 불일치는 DLT에 기록한다")
    void skipsSelfCommentAndDeadLettersInvalidRecords() throws Exception {
        start(1_048_588);
        Event self = event(true);
        awaitCommit(send(self.key(), self.json()));
        assertTrue(notifications(self).isEmpty());

        Event invalid = event(false);
        var malformed = send(invalid.key(), "{not-json");
        assertDltRecord(malformed, invalid.key(), "{not-json");
        awaitCommit(malformed);

        var wrongKey = send(invalid.post(), invalid.json());
        assertDltRecord(wrongKey, invalid.post(), invalid.json());
        awaitCommit(wrongKey);
        assertTrue(notifications(invalid).isEmpty());
    }

    @Test
    @DisplayName("중첩 답글은 직계 부모에게만 알리고 중복·자기 답글은 알림과 SSE를 추가하지 않는다")
    void deliversNestedRepliesOnlyToDirectParent() throws Exception {
        start(WebApplicationType.SERVLET, 1_048_588);
        Event root = event(false);
        Event parent = replyTo(root, UUID.randomUUID().toString());
        Event nested = replyTo(parent, UUID.randomUUID().toString());
        Event self = replyTo(parent, parent.actor());
        String origin = "http://127.0.0.1:" + application.getEnvironment().getRequiredProperty("local.server.port");
        Instant expiry = Instant.now().plusSeconds(55);
        try (var owner = SseTestStream.open(origin, root.recipient(), expiry, null);
             var rootAuthor = SseTestStream.open(origin, root.actor(), expiry, null);
             var parentAuthor = SseTestStream.open(origin, parent.actor(), expiry, null);
             var actor = SseTestStream.open(origin, nested.actor(), expiry, null)) {
            awaitCommit(send(root.key(), root.json()));
            owner.assertChange();
            awaitCommit(send(parent.key(), parent.commentJson(root.comment())));
            rootAuthor.assertChange();
            assertEquals(root.actor(), onlyNotification(parent).recipient());

            String body = nested.commentJson(parent.comment());
            awaitCommit(send(nested.key(), body));
            parentAuthor.assertChange();
            var original = onlyNotification(nested);
            assertEquals("REPLY", original.type());
            assertEquals(parent.actor(), original.recipient());
            assertEquals(nested.actor(), original.actor());
            assertEquals("POST", original.targetType());
            assertEquals(root.post(), original.target());
            assertEquals(1, database.unreadCount(parent.actor()));

            setRead(original.id());
            awaitCommit(send(nested.key(), body));
            awaitCommit(send(self.key(), self.commentJson(parent.comment())));
            var persisted = onlyNotification(nested);
            assertEquals(original.id(), persisted.id());
            assertEquals(READ_AT, persisted.readAt());
            assertEquals(1, receiptCount(nested));
            assertTrue(notifications(self).isEmpty());
            assertEquals(0, receiptCount(self));
            assertEquals(0, database.unreadCount(parent.actor()));
            assertEquals(0L, dltEndOffset());
            owner.assertQuiet();
            rootAuthor.assertQuiet();
            parentAuthor.assertQuiet();
            actor.assertQuiet();
        }
    }

    private Event replyTo(Event parent, String actor) {
        Event next = event(false);
        return new Event(next.id(), parent.post(), next.comment(), actor, parent.actor());
    }
}
