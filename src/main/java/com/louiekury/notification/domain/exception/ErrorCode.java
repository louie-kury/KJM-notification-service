package com.louiekury.notification.domain.exception;

public enum ErrorCode {
    VALIDATION_ERROR("요청 값이 올바르지 않습니다."),
    NOT_FOUND("알림을 찾을 수 없습니다.");

    private final String message;

    ErrorCode(String message) {
        this.message = message;
    }

    public String getMessage() {
        return message;
    }
}
