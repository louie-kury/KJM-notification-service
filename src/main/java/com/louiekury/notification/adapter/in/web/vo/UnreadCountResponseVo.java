package com.louiekury.notification.adapter.in.web.vo;

public final class UnreadCountResponseVo {

    private final long unreadCount;

    public UnreadCountResponseVo(long unreadCount) {
        this.unreadCount = unreadCount;
    }

    public long getUnreadCount() {
        return unreadCount;
    }
}
