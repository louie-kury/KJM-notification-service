package com.louiekury.notification.application.service.command;

import com.louiekury.notification.application.port.in.command.CreateCommentNotificationUseCase.Result;
import com.louiekury.notification.domain.model.Notification;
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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class CreateCommentNotificationServiceTest {

    private static final Clock CLOCK = Clock.fixed(
        Instant.parse("2026-12-11T23:59:59.987654321Z"),
        ZoneOffset.ofHours(9)
    );

    private final UUID event = UUID.randomUUID();
    private final UUID post = UUID.randomUUID();
    private final UUID actor = UUID.randomUUID();
    private final UUID recipient = UUID.randomUUID();
    private final List<Object> changes = new ArrayList<>();

    @Test
    @DisplayName("자기 댓글은 저장과 이벤트 발행을 건너뛴다")
    void skipsSelfCommentBeforeWritingOrPublishing() {
        var service = new CreateCommentNotificationService(
            notification -> fail("Unexpected write"),
            changes::add,
            CLOCK
        );

        assertEquals(Result.SELF_COMMENT, service.create(event, post, actor, actor, false));
        assertEquals(Result.SELF_COMMENT, service.create(event, post, actor, actor, true));
        assertTrue(changes.isEmpty());
    }

    @Test
    @DisplayName("수신자에게 새 댓글 알림을 저장할 때만 변경 이벤트를 발행한다")
    void publishesOnlyWhenTheRecipientGetsANewNotification() {
        List<Notification> attempts = new ArrayList<>();
        var service = new CreateCommentNotificationService(
            notification -> {
                attempts.add(notification);
                return attempts.size() == 1;
            },
            changes::add,
            CLOCK
        );

        assertEquals(Result.CREATED, service.create(event, post, actor, recipient, false));
        assertEquals(List.of(new UnreadCountChanged(recipient)), changes);
        assertEquals(Result.ALREADY_EXISTS, service.create(event, post, actor, recipient, false));
        assertEquals(2, attempts.size());
        for (var notification : attempts) {
            assertEquals(event, notification.getEventId());
            assertEquals(recipient, notification.getRecipientId());
            assertEquals(actor, notification.getActorId());
            assertEquals("COMMENT", notification.getType().name());
            assertEquals(post, notification.getTarget().orElseThrow().getId());
        }
        assertEquals(List.of(new UnreadCountChanged(recipient)), changes);
    }

    @Test
    @DisplayName("주입한 시계의 시간대와 관계없이 댓글 생성 시각을 UTC 초 단위로 저장한다")
    void storesCreationTimeInUtcWithSecondPrecision() {
        List<LocalDateTime> savedTimes = new ArrayList<>();
        var service = new CreateCommentNotificationService(
            notification -> savedTimes.add(notification.getCreatedAt()),
            changes::add,
            CLOCK
        );

        assertEquals(Result.CREATED, service.create(event, post, actor, recipient, false));
        assertEquals(List.of(LocalDateTime.of(2026, 12, 11, 23, 59, 59)), savedTimes);
    }

    @Test
    @DisplayName("댓글 알림 저장 실패 시 예외를 전파하고 변경 이벤트를 발행하지 않는다")
    void propagatesWriteFailureWithoutPublishing() {
        var failure = new IllegalStateException("Write failed");
        var service = new CreateCommentNotificationService(
            notification -> {
                throw failure;
            },
            changes::add,
            CLOCK
        );

        var thrown = assertThrows(
            IllegalStateException.class,
            () -> service.create(event, post, actor, recipient, false)
        );
        assertSame(failure, thrown);
        assertTrue(changes.isEmpty());
    }

    @Test
    @DisplayName("답글을 저장하면 직계 부모 작성자에게만 변경 이벤트를 발행한다")
    void publishesForDirectParentAuthor() {
        List<Notification> saved = new ArrayList<>();
        var service = new CreateCommentNotificationService(saved::add, changes::add, CLOCK);

        assertEquals(Result.CREATED, service.create(event, post, actor, recipient, true));
        assertEquals(Notification.Type.REPLY, saved.get(0).getType());
        assertEquals(recipient, saved.get(0).getRecipientId());
        assertEquals(List.of(new UnreadCountChanged(recipient)), changes);
    }
}
