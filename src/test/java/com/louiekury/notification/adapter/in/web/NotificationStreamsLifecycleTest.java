package com.louiekury.notification.adapter.in.web;

import com.louiekury.notification.adapter.in.web.exception.WebRequestException;
import com.louiekury.notification.adapter.in.web.security.GatewayIdentity;
import com.louiekury.notification.application.service.command.UnreadCountChanged;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.apache.catalina.connector.Response;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class NotificationStreamsLifecycleTest {

    @Test
    @DisplayName("지연된 연결의 큐가 가득 차면 만료나 MVC 초기화를 기다리지 않고 새 연결을 받는다")
    void releasesSaturatedWriterBeforeExpiry() throws Exception {
        var streams = new NotificationStreams(1);
        var stalled = new CountDownLatch(1);
        var response = new Response(new org.apache.coyote.Response());
        var owner = new GatewayIdentity(UUID.randomUUID(), Instant.now().plusSeconds(60));
        var nextOwner = new GatewayIdentity(UUID.randomUUID(), Instant.now().plusSeconds(60));
        try {
            streams.open(owner, stalled, response);
            assertThrows(WebRequestException.class, () -> streams.open(nextOwner, new CountDownLatch(1), response));
            for (int i = 0; i < 100; i++) {
                streams.onUnreadCountChanged(new UnreadCountChanged(owner.accountId()));
            }
            assertTrue(stalled.await(2, TimeUnit.SECONDS));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (System.nanoTime() < deadline) {
                try {
                    streams.open(nextOwner, new CountDownLatch(1), response);
                    return;
                } catch (WebRequestException busy) {
                    Thread.sleep(10);
                }
            }
            fail("The stalled connection kept the only SSE writer");
        } finally {
            streams.shutdown();
        }
    }
}
