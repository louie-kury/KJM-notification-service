package com.louiekury.notification.adapter.out.mysql;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.support.DataAccessUtils;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.louiekury.notification.application.port.in.dto.NotificationResultDto;
import com.louiekury.notification.application.port.out.NotificationRepositoryPort;

@Repository
public class NotificationRepositoryAdapter implements NotificationRepositoryPort {

    private final NamedParameterJdbcTemplate jdbc;

    public NotificationRepositoryAdapter(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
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
    public void markRead(UUID recipientId, UUID notificationId, LocalDateTime readAt) {
        jdbc.update("""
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
