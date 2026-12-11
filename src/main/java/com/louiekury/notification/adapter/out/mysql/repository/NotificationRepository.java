package com.louiekury.notification.adapter.out.mysql.repository;

import com.louiekury.notification.adapter.out.mysql.entity.NotificationEntity;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<NotificationEntity, Long> {

    long countByRecipientUuid(String recipientUuid);

    long countByRecipientUuidAndReadAtIsNull(String recipientUuid);

    Optional<NotificationEntity> findByRecipientUuidAndUuid(String recipientUuid, String uuid);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
        UPDATE NotificationEntity n SET n.readAt = :readAt
        WHERE n.recipientUuid = :recipientUuid AND n.uuid = :uuid AND n.readAt IS NULL
        """)
    int markRead(
        @Param("recipientUuid") String recipientUuid,
        @Param("uuid") String uuid,
        @Param("readAt") LocalDateTime readAt
    );

    @Query("""
        SELECT n.id FROM NotificationEntity n
        WHERE n.recipientUuid = :recipientUuid AND n.readAt IS NULL
        ORDER BY n.id
        """)
    List<Long> findUnreadIds(@Param("recipientUuid") String recipientUuid);
}
