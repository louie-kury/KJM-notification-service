package com.louiekury.notification.application.port.out;

import java.time.LocalDateTime;

public interface NotificationRetentionPort {

    int deleteReadNotifications(LocalDateTime cutoff, int batchSize);
}
