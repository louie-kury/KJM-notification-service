package com.louiekury.notification;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.WebApplicationType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfEnvironmentVariable(named = "NOTIFICATION_TEST_KAFKA_BOOTSTRAP_SERVERS", matches = ".+")
class PostLikeKafkaMysqlIntegrationTest extends KafkaMysqlFixture {

    PostLikeKafkaMysqlIntegrationTest() {
        super(EventKind.POST_LIKE);
    }

    @Test
    @DisplayName("최초 구독 전 좋아요를 작성자에게 미읽음으로 저장하고 중복은 건너뛰며 재등록은 추가한다")
    void storesUnreadForTheAuthorAndLinksToThePost() throws Exception {
        prepareBroker(1_048_588);
        Event first = event(false);
        var backlog = send(first.post(), first.json());
        startConsumers(WebApplicationType.NONE);
        awaitCommit(backlog);

        var original = onlyNotification(first);
        assertEquals("POST_LIKE", original.type());
        assertEquals(first.actor(), original.actor());
        assertEquals(first.recipient(), original.recipient());
        assertEquals("POST", original.targetType());
        assertEquals(first.post(), original.target());
        assertNull(original.readAt());
        assertEquals(1, database.unreadCount(first.recipient()));
        assertEquals(0, database.unreadCount(first.actor()));
        setRead(original.id());

        awaitCommit(send(first.post(), first.json()));
        assertEquals(original.id(), onlyNotification(first).id());
        assertEquals(READ_AT, onlyNotification(first).readAt());
        assertEquals(1, receiptCount(first));
        assertEquals(0, database.unreadCount(first.recipient()));

        Event newEvent = event(false);
        Event relike = new Event(newEvent.id(), first.post(), first.comment(), first.actor(), first.recipient());
        awaitCommit(send(relike.post(), relike.json()));
        assertEquals(first.recipient(), onlyNotification(relike).recipient());
        assertEquals(1, database.unreadCount(first.recipient()));
    }

    @Test
    @DisplayName("게시글 UUID와 다른 Kafka 키는 원문을 DLT에 보존하며 알림과 영수증을 저장하지 않는다")
    void sendsMismatchedKeyToDlt() throws Exception {
        start(1_048_588);
        Event event = event(false);
        var sent = send(event.actor(), event.json());
        assertDltRecord(sent, event.actor(), event.json());
        awaitCommit(sent);
        assertTrue(notifications(event).isEmpty());
        assertEquals(0, receiptCount(event));
    }
}
