package com.louiekury.notification.application.service.command;

import com.louiekury.notification.application.port.in.command.CreateLikeNotificationUseCase.Result;
import com.louiekury.notification.application.port.in.dto.CreateLikeNotificationDto;
import com.louiekury.notification.application.port.in.dto.CreateLikeNotificationDto.Kind;
import com.louiekury.notification.domain.model.Notification;
import java.time.Clock;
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

class CreateLikeNotificationServiceTest {

    private final UUID event = UUID.randomUUID();
    private final UUID actor = UUID.randomUUID();
    private final UUID author = UUID.randomUUID();
    private final UUID post = UUID.randomUUID();
    private final List<Object> changes = new ArrayList<>();

    @Test
    @DisplayName("신규 저장에만 작성자에게 게시글 좋아요 변경 이벤트를 발행한다")
    void createsAuthorNotificationOnce() {
        List<Notification> attempts = new ArrayList<>();
        var service = new CreateLikeNotificationService(notification -> {
            attempts.add(notification);
            return attempts.size() == 1;
        }, changes::add, Clock.systemUTC());
        var input = new CreateLikeNotificationDto(event, actor, author, post, Kind.POST_LIKE);

        assertEquals(Result.CREATED, service.create(input));
        assertEquals(Result.ALREADY_EXISTS, service.create(input));

        Notification notification = attempts.get(0);
        assertEquals(event, notification.getEventId());
        assertEquals(actor, notification.getActorId());
        assertEquals(author, notification.getRecipientId());
        assertEquals(Notification.Type.POST_LIKE, notification.getType());
        assertEquals("게시글에 새 좋아요가 달렸습니다.", notification.getContent());
        var target = notification.getTarget().orElseThrow();
        assertEquals("POST", target.getType());
        assertEquals(post, target.getId());
        assertEquals(List.of(new UnreadCountChanged(author)), changes);
    }

    @Test
    @DisplayName("댓글 좋아요는 대상 댓글의 작성자에게 저장하고 원글 상세로 연결한다")
    void createsCommentAuthorNotification() {
        List<Notification> writes = new ArrayList<>();
        var service = new CreateLikeNotificationService(writes::add, changes::add, Clock.systemUTC());

        assertEquals(Result.CREATED,
            service.create(new CreateLikeNotificationDto(event, actor, author, post, Kind.COMMENT_LIKE)));

        assertEquals(1, writes.size());
        Notification notification = writes.get(0);
        assertEquals(event, notification.getEventId());
        assertEquals(actor, notification.getActorId());
        assertEquals(author, notification.getRecipientId());
        assertEquals(Notification.Type.COMMENT_LIKE, notification.getType());
        assertEquals("댓글에 새 좋아요가 달렸습니다.", notification.getContent());
        var target = notification.getTarget().orElseThrow();
        assertEquals("POST", target.getType());
        assertEquals(post, target.getId());
        assertEquals(List.of(new UnreadCountChanged(author)), changes);
    }

    @Test
    @DisplayName("자신의 댓글에 누른 좋아요는 저장과 변경 이벤트 발행을 건너뛴다")
    void skipsSelfLike() {
        var service = new CreateLikeNotificationService(notification -> fail("Unexpected write"),
            changes::add, Clock.systemUTC());

        assertEquals(
            Result.SELF_LIKE,
            service.create(new CreateLikeNotificationDto(event, actor, actor, post, Kind.COMMENT_LIKE))
        );
        assertTrue(changes.isEmpty());
    }

    @Test
    @DisplayName("저장 예외를 전파하고 수신자 변경 이벤트를 발행하지 않는다")
    void propagatesWriteFailure() {
        var failure = new IllegalStateException("Write failed");
        var service = new CreateLikeNotificationService(notification -> {
            throw failure;
        }, changes::add, Clock.systemUTC());

        assertSame(failure, assertThrows(IllegalStateException.class,
            () -> service.create(new CreateLikeNotificationDto(event, actor, author, post, Kind.POST_LIKE))));
        assertTrue(changes.isEmpty());
    }
}
