package com.louiekury.notification.adapter.in.web.vo;

import lombok.Getter;

@Getter
public final class NotificationTargetVo {

    private final String type;
    private final String id;

    public NotificationTargetVo(String type, String id) {
        this.type = type;
        this.id = id;
    }
}
