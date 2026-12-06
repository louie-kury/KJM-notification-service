package com.louiekury.notification.application.service.command;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.louiekury.notification.application.port.in.command.CreateCommentNotificationUseCase;
import com.louiekury.notification.application.port.out.CommentNotificationWritePort;

@Service
public class CreateCommentNotificationService implements CreateCommentNotificationUseCase {

    private final CommentNotificationWritePort repository;
    private final ApplicationEventPublisher events;

    public CreateCommentNotificationService(CommentNotificationWritePort repository, ApplicationEventPublisher events) {
        this.repository = repository;
        this.events = events;
    }

    @Override
    @Transactional
    public Result create(UUID eventId, UUID postUuid, UUID commentAuthorUuid, UUID postAuthorUuid) {
        if (commentAuthorUuid.equals(postAuthorUuid)) {
            return Result.SELF_COMMENT;
        }
        boolean inserted = repository.insertCommentNotification(UUID.randomUUID(), postAuthorUuid, commentAuthorUuid,
                eventId, postUuid, LocalDateTime.now(ZoneOffset.UTC).withNano(0));
        if (!inserted) {
            return Result.ALREADY_EXISTS;
        }
        events.publishEvent(new UnreadCountChanged(postAuthorUuid));
        return Result.CREATED;
    }
}
