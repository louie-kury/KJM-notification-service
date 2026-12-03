package com.louiekury.notification.application.service.command;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.louiekury.notification.application.port.in.command.ReadNotificationUseCase;
import com.louiekury.notification.application.port.in.dto.NotificationResultDto;
import com.louiekury.notification.application.port.in.dto.ReadAllResultDto;
import com.louiekury.notification.application.port.out.NotificationRepositoryPort;
import com.louiekury.notification.domain.exception.BusinessException;
import com.louiekury.notification.domain.exception.ErrorCode;

@Service
public class ReadNotificationService implements ReadNotificationUseCase {

    private static final int UPDATE_BATCH_SIZE = 500;

    private final NotificationRepositoryPort repository;

    public ReadNotificationService(NotificationRepositoryPort repository) {
        this.repository = repository;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public NotificationResultDto readNotification(UUID recipientId, UUID notificationId) {
        repository.markRead(recipientId, notificationId, currentReadTime());
        return repository.findNotification(recipientId, notificationId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReadAllResultDto readAll(UUID recipientId) {
        // ID 할당 순서와 커밋 순서가 다를 수 있어 처음 조회한 ID를 고정한다.
        List<Long> unreadIds = repository.findUnreadIds(recipientId);
        LocalDateTime readAt = currentReadTime();
        long readCount = 0;
        for (int start = 0; start < unreadIds.size();) {
            int end = start + Math.min(UPDATE_BATCH_SIZE, unreadIds.size() - start);
            readCount += repository.markRead(recipientId, unreadIds.subList(start, end), readAt);
            start = end;
        }
        long unreadCount = repository.countUnread(recipientId);
        return new ReadAllResultDto(readCount, unreadCount, OffsetDateTime.now(ZoneOffset.UTC));
    }

    private static LocalDateTime currentReadTime() {
        return LocalDateTime.now(ZoneOffset.UTC).withNano(0);
    }
}
