package com.louiekury.notification.adapter.in.web.response;

import lombok.Getter;

@Getter
public final class ApiResponse<T> {

    private final T data;

    public ApiResponse(T data) {
        this.data = data;
    }
}
