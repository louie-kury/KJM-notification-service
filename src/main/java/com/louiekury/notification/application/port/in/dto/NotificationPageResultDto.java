package com.louiekury.notification.application.port.in.dto;

import java.util.List;

public final class NotificationPageResultDto {

    private final List<NotificationResultDto> content;
    private final int page;
    private final int size;
    private final long totalElements;

    public NotificationPageResultDto(
            List<NotificationResultDto> content, int page, int size, long totalElements) {
        this.content = List.copyOf(content);
        this.page = page;
        this.size = size;
        this.totalElements = totalElements;
    }

    public List<NotificationResultDto> getContent() {
        return content;
    }

    public int getPage() {
        return page;
    }

    public int getSize() {
        return size;
    }

    public long getTotalElements() {
        return totalElements;
    }

    public long getTotalPages() {
        return totalElements / size + (totalElements % size == 0 ? 0 : 1);
    }

    public boolean hasNext() {
        return (long) page + 1 < getTotalPages();
    }
}
