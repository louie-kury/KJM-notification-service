package com.louiekury.notification.adapter.in.web.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import com.louiekury.notification.adapter.in.web.NotificationController;
import com.louiekury.notification.adapter.in.web.NotificationStreamController;
import com.louiekury.notification.adapter.in.web.response.ApiErrorResponse;
import com.louiekury.notification.domain.exception.BusinessException;
import com.louiekury.notification.domain.exception.ErrorCode;

@RestControllerAdvice(assignableTypes = {NotificationController.class, NotificationStreamController.class})
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiErrorResponse> handleBusinessError(BusinessException exception) {
        ErrorCode errorCode = exception.getErrorCode();
        HttpStatus status = switch (errorCode) {
            case VALIDATION_ERROR -> HttpStatus.BAD_REQUEST;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
        };
        return ResponseEntity.status(status)
                .body(new ApiErrorResponse(errorCode.name(), errorCode.getMessage()));
    }

    @ExceptionHandler(WebRequestException.class)
    public ResponseEntity<ApiErrorResponse> handleRequestError(WebRequestException exception) {
        WebErrorCode errorCode = exception.getErrorCode();
        ResponseEntity.BodyBuilder response = ResponseEntity.status(errorCode.getStatus());
        if (errorCode == WebErrorCode.UNAUTHORIZED) {
            response.header(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        return response.contentType(MediaType.APPLICATION_JSON)
                .body(new ApiErrorResponse(errorCode.name(), errorCode.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpectedError(Exception exception) {
        LOGGER.error("알림함 요청 처리에 실패했습니다.", exception);
        WebErrorCode errorCode = WebErrorCode.INTERNAL_SERVER_ERROR;
        return ResponseEntity.status(errorCode.getStatus())
                .body(new ApiErrorResponse(errorCode.name(), errorCode.getMessage()));
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception exception, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (status.is5xxServerError()) {
            LOGGER.error("알림함 HTTP 요청 처리에 실패했습니다.", exception);
        }
        HttpStatus standardStatus = HttpStatus.resolve(status.value());
        String code = status.value() == HttpStatus.BAD_REQUEST.value() || standardStatus == null
                ? WebErrorCode.VALIDATION_ERROR.name()
                : standardStatus.name();
        String message = status.is5xxServerError()
                ? WebErrorCode.INTERNAL_SERVER_ERROR.getMessage()
                : WebErrorCode.VALIDATION_ERROR.getMessage();
        return super.handleExceptionInternal(exception, new ApiErrorResponse(code, message), headers, status, request);
    }
}
