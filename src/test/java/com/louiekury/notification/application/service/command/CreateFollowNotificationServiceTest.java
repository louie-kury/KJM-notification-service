package com.louiekury.notification.application.service.command;

import com.louiekury.notification.application.port.in.command.CreateFollowNotificationUseCase.Result;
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
            event -> fail("Unexpected change")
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
            changes::add
        );

        assertEquals(Result.CREATED, service.create(event, actor, recipient));
        assertEquals(List.of(new UnreadCountChanged(recipient)), changes);
        assertEquals(Result.ALREADY_EXISTS, service.create(event, actor, recipient));
        assertEquals(List.of(event, event), attempts);
        assertEquals(List.of(new UnreadCountChanged(recipient)), changes);
    }
}
