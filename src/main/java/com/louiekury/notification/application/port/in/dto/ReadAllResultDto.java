package com.louiekury.notification.application.port.in.dto;

import java.time.OffsetDateTime;

public final class ReadAllResultDto {

    private final long readCount;
    private final long unreadCount;
    private final OffsetDateTime processedAt;

    public ReadAllResultDto(long readCount, long unreadCount, OffsetDateTime processedAt) {
        this.readCount = readCount;
        this.unreadCount = unreadCount;
        this.processedAt = processedAt;
    }

    public long getReadCount() {
        return readCount;
    }

    public long getUnreadCount() {
        return unreadCount;
    }

    public OffsetDateTime getProcessedAt() {
        return processedAt;
    }
}
