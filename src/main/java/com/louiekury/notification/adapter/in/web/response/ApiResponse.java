package com.louiekury.notification.adapter.in.web.response;

public final class ApiResponse<T> {

    private final T data;

    public ApiResponse(T data) {
        this.data = data;
    }

    public T getData() {
        return data;
    }
}
