package com.louiekury.notification.adapter.in.web.vo;

import java.util.List;

import lombok.AccessLevel;
import lombok.Getter;

@Getter
public final class NotificationPageResponseVo {

    private final List<NotificationResponseVo> content;
    private final int page;
    private final int size;
    private final long totalElements;
    private final long totalPages;
    @Getter(AccessLevel.NONE)
    private final boolean hasNext;

    public NotificationPageResponseVo(List<NotificationResponseVo> content, int page, int size, long totalElements,
            long totalPages, boolean hasNext) {
        this.content = content;
        this.page = page;
        this.size = size;
        this.totalElements = totalElements;
        this.totalPages = totalPages;
        this.hasNext = hasNext;
    }

    public boolean getHasNext() {
        return hasNext;
    }
}
