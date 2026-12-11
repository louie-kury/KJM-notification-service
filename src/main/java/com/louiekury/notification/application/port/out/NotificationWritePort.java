package com.louiekury.notification.application.port.out;

import com.louiekury.notification.domain.model.Notification;

public interface NotificationWritePort {

    boolean insertIfAbsent(Notification notification);
}
