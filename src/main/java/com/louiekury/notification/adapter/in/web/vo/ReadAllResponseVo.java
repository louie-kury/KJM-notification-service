package com.louiekury.notification.adapter.in.web.vo;

public final class ReadAllResponseVo {

    private final long readCount;
    private final long unreadCount;
    private final String processedAt;

    public ReadAllResponseVo(long readCount, long unreadCount, String processedAt) {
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

    public String getProcessedAt() {
        return processedAt;
    }
}
