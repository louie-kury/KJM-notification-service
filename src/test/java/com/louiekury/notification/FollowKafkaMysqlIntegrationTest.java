package com.louiekury.notification;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.WebApplicationType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfEnvironmentVariable(named = "NOTIFICATION_TEST_KAFKA_BOOTSTRAP_SERVERS", matches = ".+")
class FollowKafkaMysqlIntegrationTest extends KafkaMysqlFixture {

    FollowKafkaMysqlIntegrationTest() {
        super(true);
    }

    @Test
    @DisplayName("최초 구독 전 팔로우를 저장하고 재기동 후 중복과 언팔로우를 건너뛰며 재팔로우만 추가한다")
    void consumesBacklogAndPreservesReadStateAcrossRestart() throws Exception {
        prepareBroker(1_048_588);
        Event first = event(false);
        var backlog = send(first.actor(), first.followJson("followed"));
        startConsumers(WebApplicationType.NONE);
        awaitCommit(backlog);
        var original = onlyNotification(first);
        assertEquals("FOLLOW", original.type());
        assertEquals(first.actor(), original.actor());
        assertEquals(first.recipient(), original.recipient());
        assertNull(original.targetType());
        assertNull(original.target());
        assertNull(original.readAt());
        assertEquals(1, database.unreadCount(first.recipient()));
        setRead(original.id());
        // Replaying this marker would produce another DLT record even when the inbox deduplicates.
        var marker = send(first.actor(), "{");
        assertDltRecord(marker, first.actor(), "{");
        awaitCommit(marker);
        assertEquals(1L, dltEndOffset());
        application.close();

        var duplicate = send(first.actor(), first.followJson("followed"));
        startConsumers(WebApplicationType.NONE);
        awaitCommit(duplicate);
        Event unfollow = samePair(first);
        awaitCommit(send(first.actor(), unfollow.followJson("unfollowed")));
        assertEquals(0, receiptCount(unfollow));
        assertTrue(notifications(unfollow).isEmpty());
        var persisted = onlyNotification(first);
        assertEquals(original.id(), persisted.id());
        assertEquals(READ_AT, persisted.readAt());
        assertEquals(0, database.unreadCount(first.recipient()));

        Event refollow = samePair(first);
        awaitCommit(send(first.actor(), refollow.followJson("followed")));
        assertEquals(first.recipient(), onlyNotification(refollow).recipient());
        assertEquals(1, database.unreadCount(first.recipient()));
        assertEquals(1L, dltEndOffset(), "The committed marker must not be consumed again");
    }

    @Test
    @DisplayName("행위자와 다른 Kafka 키는 저장하지 않고 원문을 DLT로 보낸다")
    void rejectsWrongKeyWithoutReceipt() throws Exception {
        start(1_048_588);
        Event event = event(false);
        String body = event.followJson("followed");
        var sent = send(event.recipient(), body);
        assertDltRecord(sent, event.recipient(), body);
        awaitCommit(sent);
        assertTrue(notifications(event).isEmpty());
        assertEquals(0, receiptCount(event));
    }

    private Event samePair(Event first) {
        Event next = event(false);
        return new Event(next.id(), next.post(), next.comment(), first.actor(), first.recipient());
    }
}
