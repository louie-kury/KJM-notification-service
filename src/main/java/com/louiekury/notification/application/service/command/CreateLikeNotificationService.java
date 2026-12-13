package com.louiekury.notification.application.service.command;

import com.louiekury.notification.application.port.in.command.CreateLikeNotificationUseCase;
import com.louiekury.notification.application.port.in.dto.CreateLikeNotificationDto;
import com.louiekury.notification.application.port.out.NotificationWritePort;
import com.louiekury.notification.domain.model.Notification;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CreateLikeNotificationService implements CreateLikeNotificationUseCase {

    private final NotificationWritePort repository;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public CreateLikeNotificationService(
        NotificationWritePort repository,
        ApplicationEventPublisher events,
        Clock clock
    ) {
        this.repository = repository;
        this.events = events;
        this.clock = clock;
    }

    @Override
    @Transactional
    public Result create(CreateLikeNotificationDto request) {
        LocalDateTime createdAt = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).withNano(0);
        var candidate = switch (request.getKind()) {
            case POST_LIKE -> Notification.createPostLike(
                request.getEventId(),
                request.getActorUuid(),
                request.getRecipientUuid(),
                request.getPostUuid(),
                createdAt
            );
            case COMMENT_LIKE -> Notification.createCommentLike(
                request.getEventId(),
                request.getActorUuid(),
                request.getRecipientUuid(),
                request.getPostUuid(),
                createdAt
            );
        };
        if (candidate.isEmpty()) {
            return Result.SELF_LIKE;
        }
        Notification notification = candidate.orElseThrow();
        if (!repository.insertIfAbsent(notification)) {
            return Result.ALREADY_EXISTS;
        }
        events.publishEvent(new UnreadCountChanged(notification.getRecipientId()));
        return Result.CREATED;
    }
}
