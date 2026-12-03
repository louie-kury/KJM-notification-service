package com.louiekury.notification.adapter.in.web.vo;

public final class NotificationResponseVo {

    private final String notificationId;
    private final String type;
    private final String content;
    private final String createdAt;
    private final boolean read;
    private final String readAt;
    private final NotificationTargetVo target;

    public NotificationResponseVo(String notificationId, String type, String content, String createdAt,
            boolean read, String readAt, NotificationTargetVo target) {
        this.notificationId = notificationId;
        this.type = type;
        this.content = content;
        this.createdAt = createdAt;
        this.read = read;
        this.readAt = readAt;
        this.target = target;
    }

    public String getNotificationId() {
        return notificationId;
    }

    public String getType() {
        return type;
    }

    public String getContent() {
        return content;
    }

    public String getCreatedAt() {
        return createdAt;
    }

    public boolean isRead() {
        return read;
    }

    public String getReadAt() {
        return readAt;
    }

    public NotificationTargetVo getTarget() {
        return target;
    }
}
