package com.louiekury.notification.application.service.command;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.springframework.stereotype.Service;

import com.louiekury.notification.application.port.in.command.PurgeReadNotificationsUseCase;
import com.louiekury.notification.application.port.out.NotificationRetentionPort;

@Service
public class PurgeReadNotificationsService implements PurgeReadNotificationsUseCase {

    private static final Duration READ_RETENTION = Duration.ofDays(1);
    private static final int DELETE_BATCH_SIZE = 500;

    private final NotificationRetentionPort repository;
    private final Clock clock;

    public PurgeReadNotificationsService(NotificationRetentionPort repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Override
    public long purgeExpired() {
        LocalDateTime cutoff = LocalDateTime.ofInstant(clock.instant().minus(READ_RETENTION), ZoneOffset.UTC)
                .withNano(0);
        long deleted = 0;
        int batchDeleted;
        do {
            batchDeleted = repository.deleteReadNotifications(cutoff, DELETE_BATCH_SIZE);
            deleted += batchDeleted;
        } while (batchDeleted == DELETE_BATCH_SIZE);
        return deleted;
    }
}
