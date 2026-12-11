package com.louiekury.notification.adapter.out.mysql;

import com.louiekury.notification.application.port.in.dto.NotificationResultDto;
import com.louiekury.notification.application.port.out.CommentNotificationWritePort;
import com.louiekury.notification.application.port.out.FollowNotificationWritePort;
import com.louiekury.notification.application.port.out.NotificationRepositoryPort;
import com.louiekury.notification.application.port.out.NotificationRetentionPort;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.DependsOn;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.support.DataAccessUtils;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@DependsOn(NotificationSchemaConfiguration.VERIFICATION_BEAN)
public class NotificationRepositoryAdapter implements NotificationRepositoryPort, CommentNotificationWritePort,
        FollowNotificationWritePort, NotificationRetentionPort {

    private final NamedParameterJdbcTemplate jdbc;

    public NotificationRepositoryAdapter(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean insertCommentNotification(
        UUID notificationId,
        UUID recipientId,
        UUID actorId,
        UUID eventId,
        UUID postId,
        LocalDateTime createdAt
    ) {
        var parameters = notificationParams(notificationId, recipientId, actorId, eventId, createdAt)
            .addValue("type", "COMMENT")
            .addValue("title", "새 댓글")
            .addValue("content", "게시글에 새 댓글이 달렸습니다.")
            .addValue("targetType", "POST")
            .addValue("targetUuid", postId.toString());
        return insertNotification(parameters);
    }

    @Override
    public boolean insertFollowNotification(
        UUID notificationId,
        UUID recipientId,
        UUID actorId,
        UUID eventId,
        LocalDateTime createdAt
    ) {
        var parameters = notificationParams(notificationId, recipientId, actorId, eventId, createdAt)
            .addValue("type", "FOLLOW")
            .addValue("title", "새 팔로워")
            .addValue("content", "새 팔로워가 있습니다.")
            .addValue("targetType", null)
            .addValue("targetUuid", null);
        return insertNotification(parameters);
    }

    private static MapSqlParameterSource notificationParams(
        UUID notificationId,
        UUID recipientId,
        UUID actorId,
        UUID eventId,
        LocalDateTime createdAt
    ) {
        return params(recipientId)
            .addValue("notificationId", notificationId.toString())
            .addValue("actorId", actorId.toString())
            .addValue("eventId", eventId.toString())
            .addValue("createdAt", createdAt);
    }

    private boolean insertNotification(MapSqlParameterSource parameters) {
        try {
            jdbc.update(
                """
                INSERT INTO notification_event_receipt (recipient_uuid, event_id)
                VALUES (:recipientId, :eventId)
                """,
                parameters
            );
        } catch (DuplicateKeyException exception) {
            return false;
        }
        jdbc.update(
            """
            INSERT INTO notification (
                uuid, recipient_uuid, actor_uuid, event_id, type, title, content,
                target_type, target_uuid, read_at, created_at
            ) VALUES (
                :notificationId, :recipientId, :actorId, :eventId, :type, :title,
                :content, :targetType, :targetUuid, NULL, :createdAt
            )
            """,
            parameters
        );
        return true;
    }

    @Override
    public List<NotificationResultDto> findPage(UUID recipientId, long offset, int size) {
        return jdbc.query("""
                SELECT uuid, type, content, created_at, read_at, target_type, target_uuid
                FROM notification
                WHERE recipient_uuid = :recipientId
                ORDER BY created_at DESC, id DESC
                LIMIT :size OFFSET :offset
                """, params(recipientId).addValue("size", size).addValue("offset", offset),
                NotificationRepositoryAdapter::mapNotification);
    }

    @Override
    public long countNotifications(UUID recipientId) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM notification WHERE recipient_uuid = :recipientId
                """, params(recipientId), Long.class);
    }

    @Override
    public long countUnread(UUID recipientId) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM notification
                WHERE recipient_uuid = :recipientId AND read_at IS NULL
                """, params(recipientId), Long.class);
    }

    @Override
    public Optional<NotificationResultDto> findNotification(UUID recipientId, UUID notificationId) {
        return DataAccessUtils.optionalResult(jdbc.query("""
                SELECT uuid, type, content, created_at, read_at, target_type, target_uuid
                FROM notification
                WHERE recipient_uuid = :recipientId AND uuid = :notificationId
                """, params(recipientId).addValue("notificationId", notificationId.toString()),
                NotificationRepositoryAdapter::mapNotification));
    }

    @Override
    public int markRead(UUID recipientId, UUID notificationId, LocalDateTime readAt) {
        return jdbc.update("""
                UPDATE notification SET read_at = :readAt
                WHERE recipient_uuid = :recipientId AND uuid = :notificationId AND read_at IS NULL
                """, params(recipientId).addValue("notificationId", notificationId.toString())
                .addValue("readAt", readAt));
    }

    @Override
    public List<Long> findUnreadIds(UUID recipientId) {
        return jdbc.queryForList("""
                SELECT id FROM notification
                WHERE recipient_uuid = :recipientId AND read_at IS NULL
                ORDER BY id
                """, params(recipientId), Long.class);
    }

    @Override
    public int markRead(UUID recipientId, List<Long> ids, LocalDateTime readAt) {
        return jdbc.update("""
                UPDATE notification SET read_at = :readAt
                WHERE recipient_uuid = :recipientId AND id IN (:ids) AND read_at IS NULL
                ORDER BY id
                """, params(recipientId).addValue("ids", ids).addValue("readAt", readAt));
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public int deleteReadNotifications(LocalDateTime cutoff, int batchSize) {
        return jdbc.update("""
                DELETE FROM notification
                WHERE read_at <= :cutoff
                ORDER BY read_at, id
                LIMIT :batchSize
                """, new MapSqlParameterSource("cutoff", cutoff).addValue("batchSize", batchSize));
    }

    private static MapSqlParameterSource params(UUID recipientId) {
        return new MapSqlParameterSource("recipientId", recipientId.toString());
    }

    private static NotificationResultDto mapNotification(ResultSet row, int rowNumber) throws SQLException {
        return new NotificationResultDto(
                row.getString("uuid"),
                row.getString("type"),
                row.getString("content"),
                utcTime(row.getObject("created_at", LocalDateTime.class)),
                utcTime(row.getObject("read_at", LocalDateTime.class)),
                row.getString("target_type"),
                row.getString("target_uuid"));
    }

    private static OffsetDateTime utcTime(LocalDateTime time) {
        return time == null ? null : time.atOffset(ZoneOffset.UTC);
    }
}
