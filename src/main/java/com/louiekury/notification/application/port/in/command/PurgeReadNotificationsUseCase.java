package com.louiekury.notification.application.port.in.command;

public interface PurgeReadNotificationsUseCase {

    long purgeExpired();
}
