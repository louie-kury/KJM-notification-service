package com.louiekury.notification.application.service.command;

import com.louiekury.notification.application.port.in.command.CreateFollowNotificationUseCase.Result;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.fail;

class CreateFollowNotificationServiceTest {

    @Test
    @DisplayName("자기 팔로우는 저장과 이벤트 발행을 건너뛴다")
    void skipsSelfFollowBeforeWritingOrPublishing() {
        var service = new CreateFollowNotificationService(
            (id, recipient, actor, event, time) -> fail("Unexpected write"),
            event -> fail("Unexpected change"),
            Clock.systemUTC()
        );
        UUID account = UUID.randomUUID();
        assertEquals(Result.SELF_FOLLOW, service.create(UUID.randomUUID(), account, account));
    }

    @Test
    @DisplayName("수신자에게 새 팔로우 알림을 저장할 때만 변경 이벤트를 발행한다")
    void publishesOnlyWhenTheRecipientGetsANewNotification() {
        UUID actor = UUID.randomUUID();
        UUID recipient = UUID.randomUUID();
        UUID event = UUID.randomUUID();
        List<Object> changes = new ArrayList<>();
        List<UUID> attempts = new ArrayList<>();
        var service = new CreateFollowNotificationService(
            (id, owner, follower, eventId, time) -> {
                assertNotNull(id);
                assertNotNull(time);
                assertEquals(recipient, owner);
                assertEquals(actor, follower);
                attempts.add(eventId);
                return attempts.size() == 1;
            },
            changes::add,
            Clock.systemUTC()
        );

        assertEquals(Result.CREATED, service.create(event, actor, recipient));
        assertEquals(List.of(new UnreadCountChanged(recipient)), changes);
        assertEquals(Result.ALREADY_EXISTS, service.create(event, actor, recipient));
        assertEquals(List.of(event, event), attempts);
        assertEquals(List.of(new UnreadCountChanged(recipient)), changes);
    }

    @Test
    @DisplayName("주입한 시계의 시간대와 관계없이 팔로우 생성 시각을 UTC 초 단위로 저장한다")
    void storesCreationTimeInUtcWithSecondPrecision() {
        Clock clock = Clock.fixed(
            Instant.parse("2026-12-11T23:59:59.987654321Z"),
            ZoneOffset.ofHours(9)
        );
        List<LocalDateTime> savedTimes = new ArrayList<>();
        var service = new CreateFollowNotificationService(
            (id, recipient, actor, event, time) -> savedTimes.add(time),
            event -> {},
            clock
        );

        assertEquals(
            Result.CREATED,
            service.create(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID())
        );
        assertEquals(List.of(LocalDateTime.of(2026, 12, 11, 23, 59, 59)), savedTimes);
    }
}
