package com.louiekury.notification.adapter.in.web.vo;

public final class NotificationTargetVo {

    private final String type;
    private final String id;

    public NotificationTargetVo(String type, String id) {
        this.type = type;
        this.id = id;
    }

    public String getType() {
        return type;
    }

    public String getId() {
        return id;
    }
}
