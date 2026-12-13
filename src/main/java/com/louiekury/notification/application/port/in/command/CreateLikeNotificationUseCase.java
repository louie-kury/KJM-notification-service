package com.louiekury.notification.application.port.in.command;

import com.louiekury.notification.application.port.in.dto.CreateLikeNotificationDto;

public interface CreateLikeNotificationUseCase {

    Result create(CreateLikeNotificationDto request);

    enum Result {
        CREATED,
        ALREADY_EXISTS,
        SELF_LIKE
    }
}
