package com.louiekury.notification.application.service.query;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.louiekury.notification.application.port.in.dto.NotificationPageResultDto;
import com.louiekury.notification.application.port.in.dto.NotificationResultDto;
import com.louiekury.notification.application.port.in.query.NotificationInboxQueryUseCase;
import com.louiekury.notification.application.port.out.NotificationRepositoryPort;
import com.louiekury.notification.domain.exception.BusinessException;
import com.louiekury.notification.domain.exception.ErrorCode;

@Service
public class NotificationInboxQueryService implements NotificationInboxQueryUseCase {

    private final NotificationRepositoryPort repository;

    public NotificationInboxQueryService(NotificationRepositoryPort repository) {
        this.repository = repository;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public NotificationPageResultDto getNotifications(UUID recipientId, int page, int size) {
        if (page < 0 || size < 1 || size > 50) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        long offset = (long) page * size;
        long totalElements = repository.countNotifications(recipientId);
        List<NotificationResultDto> content = offset < totalElements
                ? repository.findPage(recipientId, offset, size)
                : List.of();
        return new NotificationPageResultDto(content, page, size, totalElements);
    }

    @Override
    @Transactional(readOnly = true)
    public long getUnreadCount(UUID recipientId) {
        return repository.countUnread(recipientId);
    }
}
