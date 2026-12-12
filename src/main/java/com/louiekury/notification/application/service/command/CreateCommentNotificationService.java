package com.louiekury.notification.application.service.command;

import com.louiekury.notification.application.port.in.command.CreateCommentNotificationUseCase;
import com.louiekury.notification.application.port.out.NotificationWritePort;
import com.louiekury.notification.domain.model.Notification;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CreateCommentNotificationService implements CreateCommentNotificationUseCase {

    private final NotificationWritePort repository;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public CreateCommentNotificationService(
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
    public Result create(UUID eventId, UUID postUuid, UUID commentAuthorUuid, UUID recipientUuid, boolean reply) {
        LocalDateTime createdAt = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).withNano(0);
        var candidate = reply
            ? Notification.createReply(eventId, postUuid, commentAuthorUuid, recipientUuid, createdAt)
            : Notification.createComment(eventId, postUuid, commentAuthorUuid, recipientUuid, createdAt);
        if (candidate.isEmpty()) {
            return Result.SELF_COMMENT;
        }
        Notification notification = candidate.orElseThrow();
        if (!repository.insertIfAbsent(notification)) {
            return Result.ALREADY_EXISTS;
        }
        events.publishEvent(new UnreadCountChanged(notification.getRecipientId()));
        return Result.CREATED;
    }
}
