package com.louiekury.notification.adapter.in.web.vo;

import lombok.Getter;

@Getter
public final class UnreadCountResponseVo {

    private final long unreadCount;

    public UnreadCountResponseVo(long unreadCount) {
        this.unreadCount = unreadCount;
    }
}
