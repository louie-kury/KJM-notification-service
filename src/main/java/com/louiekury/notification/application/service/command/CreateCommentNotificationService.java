package com.louiekury.notification.application.service.command;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.louiekury.notification.application.port.in.command.CreateCommentNotificationUseCase;
import com.louiekury.notification.application.port.out.CommentNotificationWritePort;

@Service
public class CreateCommentNotificationService implements CreateCommentNotificationUseCase {

    private final CommentNotificationWritePort repository;

    public CreateCommentNotificationService(CommentNotificationWritePort repository) {
        this.repository = repository;
    }

    @Override
    @Transactional
    public Result create(UUID eventId, UUID postUuid, UUID commentAuthorUuid, UUID postAuthorUuid) {
        if (commentAuthorUuid.equals(postAuthorUuid)) {
            return Result.SELF_COMMENT;
        }
        boolean inserted = repository.insertCommentNotification(UUID.randomUUID(), postAuthorUuid, commentAuthorUuid,
                eventId, postUuid, LocalDateTime.now(ZoneOffset.UTC).withNano(0));
        return inserted ? Result.CREATED : Result.ALREADY_EXISTS;
    }
}
