package com.louiekury.notification.adapter.in.scheduling;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.louiekury.notification.application.port.in.command.PurgeReadNotificationsUseCase;

@Component
class NotificationRetentionScheduler {

    private static final Logger LOGGER = LoggerFactory.getLogger(NotificationRetentionScheduler.class);

    private final PurgeReadNotificationsUseCase purge;

    NotificationRetentionScheduler(PurgeReadNotificationsUseCase purge) {
        this.purge = purge;
    }

    @Scheduled(initialDelayString = "PT1H", fixedDelayString = "PT1H")
    void purgeExpiredNotifications() {
        long deleted = purge.purgeExpired();
        LOGGER.info("Read notification cleanup completed: deleted={}", deleted);
    }
}
