package com.louiekury.notification.application.service.command;

import com.louiekury.notification.application.port.in.command.CreateFollowNotificationUseCase;
import com.louiekury.notification.application.port.out.FollowNotificationWritePort;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CreateFollowNotificationService implements CreateFollowNotificationUseCase {

    private final FollowNotificationWritePort repository;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public CreateFollowNotificationService(
        FollowNotificationWritePort repository,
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
        if (actorUuid.equals(recipientUuid)) {
            return Result.SELF_FOLLOW;
        }
        boolean inserted = repository.insertFollowNotification(
            UUID.randomUUID(),
            recipientUuid,
            actorUuid,
            eventId,
            LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).withNano(0)
        );
        if (!inserted) {
            return Result.ALREADY_EXISTS;
        }
        events.publishEvent(new UnreadCountChanged(recipientUuid));
        return Result.CREATED;
    }
}
