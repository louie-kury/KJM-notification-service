package com.louiekury.notification.application.service.command;

import java.util.UUID;

public record UnreadCountChanged(UUID recipientId) {
}
