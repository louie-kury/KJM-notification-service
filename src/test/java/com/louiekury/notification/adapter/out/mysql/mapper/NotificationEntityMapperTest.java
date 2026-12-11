package com.louiekury.notification.adapter.out.mysql.mapper;

import com.louiekury.notification.adapter.out.mysql.entity.NotificationEntity;
import com.louiekury.notification.domain.model.Notification;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class NotificationEntityMapperTest {

    private final UUID actor = UUID.randomUUID();
    private final UUID recipient = UUID.randomUUID();
    private final UUID event = UUID.randomUUID();
    private final UUID post = UUID.randomUUID();
    private final LocalDateTime createdAt = LocalDateTime.of(2026, 12, 11, 23, 59, 59);

    @Test
    @DisplayName("새 댓글의 외부 식별자와 게시글 대상을 보존하고 내부 키와 읽음 시각은 비워 둔다")
    void mapsNewCommentWithPostTarget() {
        var comment = Notification.createComment(event, post, actor, recipient, createdAt).orElseThrow();

        var entity = NotificationEntityMapper.toEntity(comment);

        assertNull(entity.getId());
        assertEquals(comment.getNotificationId().toString(), entity.getUuid());
        assertEquals(recipient.toString(), entity.getRecipientUuid());
        assertEquals(actor.toString(), entity.getActorUuid());
        assertEquals(event.toString(), entity.getEventId());
        assertEquals("COMMENT", entity.getType());
        assertEquals(comment.getTitle(), entity.getTitle());
        assertEquals(comment.getContent(), entity.getContent());
        assertEquals("POST", entity.getTargetType());
        assertEquals(post.toString(), entity.getTargetUuid());
        assertEquals(createdAt, entity.getCreatedAt());
        assertNull(entity.getReadAt());
    }

    @Test
    @DisplayName("미읽음 팔로우는 저장과 조회 모두에서 이동 대상 두 값과 읽음 시각이 없다")
    void preservesAbsentFollowTargetAndReadTime() {
        var follow = Notification.createFollow(event, actor, recipient, createdAt).orElseThrow();

        var entity = NotificationEntityMapper.toEntity(follow);
        var result = NotificationEntityMapper.toResult(entity);

        assertNull(entity.getTargetType());
        assertNull(entity.getTargetUuid());
        assertNull(entity.getReadAt());
        assertEquals("FOLLOW", result.getType());
        assertNull(result.getTargetType());
        assertNull(result.getTargetId());
        assertNull(result.getReadAt());
    }

    @Test
    @DisplayName("기존 알림 조회는 저장된 종류와 문구를 보존하고 생성과 읽음 시각을 UTC로 반환한다")
    void mapsStoredValuesWithoutRecreatingTheNotification() {
        String uuid = UUID.randomUUID().toString();
        LocalDateTime readAt = createdAt.plusSeconds(1);
        var entity = new NotificationEntity(
            uuid,
            recipient.toString(),
            actor.toString(),
            event.toString(),
            "REPLY",
            "기존 제목",
            "기존 답글 내용",
            "POST",
            post.toString(),
            createdAt,
            readAt
        );

        var result = NotificationEntityMapper.toResult(entity);

        assertEquals(uuid, result.getNotificationId());
        assertEquals("REPLY", result.getType());
        assertEquals("기존 답글 내용", result.getContent());
        assertEquals("POST", result.getTargetType());
        assertEquals(post.toString(), result.getTargetId());
        assertEquals(createdAt.atOffset(ZoneOffset.UTC), result.getCreatedAt());
        assertEquals(readAt.atOffset(ZoneOffset.UTC), result.getReadAt());
    }
}
