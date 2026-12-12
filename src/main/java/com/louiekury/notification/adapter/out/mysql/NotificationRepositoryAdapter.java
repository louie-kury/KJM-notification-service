package com.louiekury.notification.adapter.out.mysql;

import com.louiekury.notification.adapter.out.mysql.entity.NotificationEntity;
import com.louiekury.notification.adapter.out.mysql.mapper.NotificationEntityMapper;
import com.louiekury.notification.adapter.out.mysql.repository.NotificationRepository;
import com.louiekury.notification.application.port.in.dto.NotificationResultDto;
import com.louiekury.notification.application.port.out.NotificationRepositoryPort;
import com.louiekury.notification.application.port.out.NotificationRetentionPort;
import com.louiekury.notification.application.port.out.NotificationWritePort;
import com.louiekury.notification.domain.model.Notification;
import jakarta.persistence.EntityManager;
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
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@DependsOn(NotificationSchemaConfiguration.VERIFICATION_BEAN)
public class NotificationRepositoryAdapter implements NotificationRepositoryPort,
    NotificationWritePort, NotificationRetentionPort {

    private final NamedParameterJdbcTemplate jdbc;
    private final NotificationRepository repository;
    private final EntityManager entityManager;

    public NotificationRepositoryAdapter(
        NamedParameterJdbcTemplate jdbc,
        NotificationRepository repository,
        EntityManager entityManager
    ) {
        this.jdbc = jdbc;
        this.repository = repository;
        this.entityManager = entityManager;
    }

    @Override
    public boolean insertIfAbsent(Notification notification) {
        var parameters = params(notification.getRecipientId())
            .addValue("eventId", notification.getEventId().toString());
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
        repository.saveAndFlush(NotificationEntityMapper.toEntity(notification));
        return true;
    }

    @Override
    public List<NotificationResultDto> findPage(UUID recipientId, long offset, int size) {
        // JPA의 시작 위치가 int를 넘는 경우에도 기존 long 범위를 유지한다.
        if (offset > Integer.MAX_VALUE) {
            return jdbc.query(
                """
                SELECT uuid, type, content, created_at, read_at, target_type, target_uuid
                FROM notification
                WHERE recipient_uuid = :recipientId
                ORDER BY created_at DESC, id DESC
                LIMIT :size OFFSET :offset
                """,
                params(recipientId).addValue("size", size).addValue("offset", offset),
                NotificationRepositoryAdapter::mapNotification
            );
        }
        return entityManager.createQuery(
            """
            SELECT n FROM NotificationEntity n
            WHERE n.recipientUuid = :recipientUuid
            ORDER BY n.createdAt DESC, n.id DESC
            """,
            NotificationEntity.class
        )
            .setParameter("recipientUuid", recipientId.toString())
            .setFirstResult((int) offset)
            .setMaxResults(size)
            .getResultList()
            .stream()
            .map(NotificationEntityMapper::toResult)
            .toList();
    }

    @Override
    public long countNotifications(UUID recipientId) {
        return repository.countByRecipientUuid(recipientId.toString());
    }

    @Override
    public long countUnread(UUID recipientId) {
        return repository.countByRecipientUuidAndReadAtIsNull(recipientId.toString());
    }

    @Override
    public Optional<NotificationResultDto> findNotification(UUID recipientId, UUID notificationId) {
        return repository.findByRecipientUuidAndUuid(recipientId.toString(), notificationId.toString())
            .map(NotificationEntityMapper::toResult);
    }

    @Override
    public int markRead(UUID recipientId, UUID notificationId, LocalDateTime readAt) {
        return repository.markRead(recipientId.toString(), notificationId.toString(), readAt);
    }

    @Override
    public List<Long> findUnreadIds(UUID recipientId) {
        return repository.findUnreadIds(recipientId.toString());
    }

    @Override
    public int markRead(UUID recipientId, List<Long> ids, LocalDateTime readAt) {
        int updated = jdbc.update(
            """
            UPDATE notification SET read_at = :readAt
            WHERE recipient_uuid = :recipientId AND id IN (:ids) AND read_at IS NULL
            ORDER BY id
            """,
            params(recipientId).addValue("ids", ids).addValue("readAt", readAt)
        );
        entityManager.clear();
        return updated;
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
