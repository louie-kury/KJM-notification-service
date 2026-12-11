package com.louiekury.notification;

import com.louiekury.notification.application.port.in.command.CreateFollowNotificationUseCase.Result;
import com.louiekury.notification.application.service.command.CreateFollowNotificationService;
import com.louiekury.notification.application.service.command.UnreadCountChanged;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.fail;

class CreateFollowNotificationServiceTest {

    @Test
    void skipsSelfFollowBeforeWritingOrPublishing() {
        var service = new CreateFollowNotificationService(
            (id, recipient, actor, event, time) -> fail("Unexpected write"),
            event -> fail("Unexpected change"));
        UUID account = UUID.randomUUID();
        assertEquals(Result.SELF_FOLLOW, service.create(UUID.randomUUID(), account, account));
    }

    @Test
    void publishesOnlyWhenTheRecipientGetsANewNotification() {
        UUID actor = UUID.randomUUID();
        UUID recipient = UUID.randomUUID();
        UUID event = UUID.randomUUID();
        List<Object> changes = new ArrayList<>();
        List<UUID> attempts = new ArrayList<>();
        var service = new CreateFollowNotificationService((id, owner, follower, eventId, time) -> {
            assertNotNull(id);
            assertNotNull(time);
            assertEquals(recipient, owner);
            assertEquals(actor, follower);
            attempts.add(eventId);
            return attempts.size() == 1;
        }, changes::add);

        assertEquals(Result.CREATED, service.create(event, actor, recipient));
        assertEquals(List.of(new UnreadCountChanged(recipient)), changes);
        assertEquals(Result.ALREADY_EXISTS, service.create(event, actor, recipient));
        assertEquals(List.of(event, event), attempts);
        assertEquals(List.of(new UnreadCountChanged(recipient)), changes);
    }
}
