package com.louiekury.notification.application.service.command;

import com.louiekury.notification.application.port.in.command.CreateFollowNotificationUseCase;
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
public class CreateFollowNotificationService implements CreateFollowNotificationUseCase {

    private final NotificationWritePort repository;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public CreateFollowNotificationService(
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
    public Result create(UUID eventId, UUID actorUuid, UUID recipientUuid) {
        var candidate = Notification.createFollow(
            eventId,
            actorUuid,
            recipientUuid,
            LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).withNano(0)
        );
        if (candidate.isEmpty()) {
            return Result.SELF_FOLLOW;
        }
        Notification notification = candidate.orElseThrow();
        if (!repository.insertIfAbsent(notification)) {
            return Result.ALREADY_EXISTS;
        }
        events.publishEvent(new UnreadCountChanged(notification.getRecipientId()));
        return Result.CREATED;
    }
}
