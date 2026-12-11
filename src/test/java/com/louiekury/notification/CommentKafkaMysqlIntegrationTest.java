package com.louiekury.notification;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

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

        var first = send(event.post(), event.json(1));
        awaitCommit(first);
        var original = onlyNotification(event);
        assertEquals(event.recipient(), original.recipient());
        assertEquals(event.actor(), original.actor());
        assertEquals("COMMENT", original.type());
        assertEquals("POST", original.targetType());
        assertEquals(event.post(), original.target());
        assertNull(original.readAt());

        setRead(original.id());
        var duplicate = send(event.post(), event.json(1));
        assertTrue(duplicate.offset() > first.offset());
        awaitCommit(duplicate);
        var persisted = onlyNotification(event);
        assertEquals(original.id(), persisted.id());
        assertEquals(READ_AT, persisted.readAt());
    }

    @Test
    @DisplayName("자기 댓글은 저장을 건너뛰고 잘못된 JSON과 지원하지 않는 버전은 DLT에 기록한다")
    void skipsSelfCommentAndDeadLettersInvalidRecords() throws Exception {
        start(1_048_588);
        Event self = event(true);
        awaitCommit(send(self.post(), self.json(1)));
        assertTrue(notifications(self).isEmpty());

        Event invalid = event(false);
        var malformed = send(invalid.post(), "{not-json");
        assertDltRecord(malformed, invalid.post(), "{not-json");
        awaitCommit(malformed);

        var wrongVersion = send(invalid.post(), invalid.json(2));
        assertDltRecord(wrongVersion, invalid.post(), invalid.json(2));
        awaitCommit(wrongVersion);
        assertTrue(notifications(invalid).isEmpty());
    }
}
