package com.louiekury.notification.adapter.in.web.exception;

public class WebRequestException extends RuntimeException {

    private final WebErrorCode errorCode;

    public WebRequestException(WebErrorCode errorCode) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
    }

    public WebErrorCode getErrorCode() {
        return errorCode;
    }
}
