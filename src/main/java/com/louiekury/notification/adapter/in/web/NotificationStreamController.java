package com.louiekury.notification.adapter.in.web;

import java.security.Principal;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.DeferredResult;

import com.louiekury.notification.adapter.in.web.exception.WebErrorCode;
import com.louiekury.notification.adapter.in.web.exception.WebRequestException;
import com.louiekury.notification.adapter.in.web.security.GatewayIdentity;

@RestController
public class NotificationStreamController {

    static final String STREAM_PATH = "/api/notifications/stream";
    private final NotificationStreams streams;

    public NotificationStreamController(NotificationStreams streams) {
        this.streams = streams;
    }

    @GetMapping(value = STREAM_PATH, produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public DeferredResult<Void> stream(Principal principal, HttpServletRequest request, HttpServletResponse response) {
        if (!(principal instanceof GatewayIdentity identity)) {
            throw new WebRequestException(WebErrorCode.UNAUTHORIZED);
        }
        return streams.open(identity, NotificationStreamReadiness.register(request), response);
    }
}
