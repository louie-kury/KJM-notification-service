package com.louiekury.notification.domain.model;

import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NotificationTest {

    private final UUID event = UUID.randomUUID();
    private final UUID post = UUID.randomUUID();
    private final UUID actor = UUID.randomUUID();
    private final UUID recipient = UUID.randomUUID();
    private final LocalDateTime time = LocalDateTime.of(2026, 12, 11, 23, 59, 59);

    @Test
    @DisplayName("댓글 알림은 게시글 작성자에게 전달하고 해당 게시글로 이동한다")
    void createsCommentForPostAuthorWithPostTarget() {
        var notification = Notification.createComment(event, post, actor, recipient, time).orElseThrow();

        assertIdentity(notification);
        assertEquals("COMMENT", notification.getType().name());
        assertEquals("새 댓글", notification.getTitle());
        assertEquals("게시글에 새 댓글이 달렸습니다.", notification.getContent());
        var target = notification.getTarget().orElseThrow();
        assertEquals("POST", target.getType());
        assertEquals(post, target.getId());
        var repeated = Notification.createComment(event, post, actor, recipient, time).orElseThrow();
        assertNotEquals(notification.getNotificationId(), repeated.getNotificationId());
    }

    @Test
    @DisplayName("팔로우 알림은 팔로우받은 회원에게 전달하고 이동 대상이 없다")
    void createsFollowForFollowedMemberWithoutTarget() {
        var notification = Notification.createFollow(event, actor, recipient, time).orElseThrow();

        assertIdentity(notification);
        assertEquals("FOLLOW", notification.getType().name());
        assertEquals("새 팔로워", notification.getTitle());
        assertEquals("새 팔로워가 있습니다.", notification.getContent());
        assertTrue(notification.getTarget().isEmpty());
        var repeated = Notification.createFollow(event, actor, recipient, time).orElseThrow();
        assertNotEquals(notification.getNotificationId(), repeated.getNotificationId());
    }

    private void assertIdentity(Notification notification) {
        assertNotNull(notification.getNotificationId());
        assertNotEquals(event, notification.getNotificationId());
        assertEquals(event, notification.getEventId());
        assertEquals(actor, notification.getActorId());
        assertEquals(recipient, notification.getRecipientId());
        assertEquals(time, notification.getCreatedAt());
    }

    @Test
    @DisplayName("행위자와 수신자가 같으면 댓글과 답글, 팔로우 알림을 만들지 않는다")
    void skipsSelfNotifications() {
        assertTrue(Notification.createComment(event, post, actor, actor, time).isEmpty());
        assertTrue(Notification.createReply(event, post, actor, actor, time).isEmpty());
        assertTrue(Notification.createFollow(event, actor, actor, time).isEmpty());
    }

    @Test
    @DisplayName("댓글의 필수값이 누락되면 자기 댓글이라도 입력 오류를 알린다")
    void rejectsMissingCommentFieldsBeforeSelfCheck() {
        assertThrows(NullPointerException.class, () -> Notification.createComment(null, post, actor, actor, time));
        assertThrows(NullPointerException.class, () -> Notification.createComment(event, null, actor, actor, time));
        assertThrows(NullPointerException.class, () -> Notification.createComment(event, post, null, recipient, time));
        assertThrows(NullPointerException.class, () -> Notification.createComment(event, post, actor, null, time));
        assertThrows(NullPointerException.class, () -> Notification.createComment(event, post, actor, actor, null));
    }

    @Test
    @DisplayName("팔로우의 필수값이 누락되면 자기 팔로우라도 입력 오류를 알린다")
    void rejectsMissingFollowFieldsBeforeSelfCheck() {
        assertThrows(NullPointerException.class, () -> Notification.createFollow(null, actor, actor, time));
        assertThrows(NullPointerException.class, () -> Notification.createFollow(event, null, recipient, time));
        assertThrows(NullPointerException.class, () -> Notification.createFollow(event, actor, null, time));
        assertThrows(NullPointerException.class, () -> Notification.createFollow(event, actor, actor, null));
    }

    @Test
    @DisplayName("답글 알림은 직계 부모 작성자에게 전달하고 게시글로 이동한다")
    void createsReplyWithPostTarget() {
        var notification = Notification.createReply(event, post, actor, recipient, time).orElseThrow();

        assertIdentity(notification);
        assertEquals("REPLY", notification.getType().name());
        assertEquals("새 답글", notification.getTitle());
        assertEquals("댓글에 새 답글이 달렸습니다.", notification.getContent());
        var target = notification.getTarget().orElseThrow();
        assertEquals("POST", target.getType());
        assertEquals(post, target.getId());
    }
}
