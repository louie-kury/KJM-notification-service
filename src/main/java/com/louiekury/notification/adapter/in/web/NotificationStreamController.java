package com.louiekury.notification.adapter.in.web;

import java.security.Principal;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.DeferredResult;

import com.louiekury.notification.adapter.in.web.exception.WebErrorCode;
import com.louiekury.notification.adapter.in.web.exception.WebRequestException;
import com.louiekury.notification.adapter.in.web.response.ApiErrorResponse;
import com.louiekury.notification.adapter.in.web.security.GatewayIdentity;

@RestController
public class NotificationStreamController {

    static final String STREAM_PATH = "/api/notifications/stream";
    private final NotificationStreams streams;

    public NotificationStreamController(NotificationStreams streams) {
        this.streams = streams;
    }

    @Operation(summary = "알림 스트림 구독", description = "로그인한 계정의 미읽음 수가 바뀌면 UNREAD_COUNT_CHANGED 이벤트를 전송합니다.")
    @ApiResponse(responseCode = "200", description = "SSE 연결이 열립니다. 연결을 유지하는 동안 30초마다 주석을 전송합니다.",
            content = @Content(mediaType = MediaType.TEXT_EVENT_STREAM_VALUE,
                    schema = @Schema(type = "string", example = "event:UNREAD_COUNT_CHANGED\ndata:{}\n\n")))
    @ApiResponse(responseCode = "401", description = "UNAUTHORIZED — 인증 정보가 유효하지 않거나 스트림 개설 전에 만료됐습니다.",
            headers = @Header(name = HttpHeaders.WWW_AUTHENTICATE, schema = @Schema(type = "string", example = "Bearer")),
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = ApiErrorResponse.class)))
    @ApiResponse(responseCode = "503", description = "NOTIFICATION_STREAM_UNAVAILABLE — 연결 한도 초과나 전송 대기열 포화 등으로 스트림을 열 수 없습니다.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = ApiErrorResponse.class)))
    @GetMapping(value = STREAM_PATH, produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public DeferredResult<Void> stream(Principal principal, HttpServletRequest request, HttpServletResponse response) {
        if (!(principal instanceof GatewayIdentity identity)) {
            throw new WebRequestException(WebErrorCode.UNAUTHORIZED);
        }
        return streams.open(identity, NotificationStreamReadiness.register(request), response);
    }
}
