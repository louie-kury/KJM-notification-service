package com.louiekury.notification.adapter.in.web;

import java.security.Principal;
import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.louiekury.notification.adapter.in.web.exception.WebErrorCode;
import com.louiekury.notification.adapter.in.web.exception.WebRequestException;
import com.louiekury.notification.adapter.in.web.mapper.NotificationVoMapper;
import com.louiekury.notification.adapter.in.web.response.ApiResponse;
import com.louiekury.notification.adapter.in.web.vo.NotificationPageResponseVo;
import com.louiekury.notification.adapter.in.web.vo.NotificationResponseVo;
import com.louiekury.notification.adapter.in.web.vo.ReadAllResponseVo;
import com.louiekury.notification.adapter.in.web.vo.UnreadCountResponseVo;
import com.louiekury.notification.application.port.in.command.ReadNotificationUseCase;
import com.louiekury.notification.application.port.in.query.NotificationInboxQueryUseCase;
import com.louiekury.notification.domain.exception.BusinessException;
import com.louiekury.notification.domain.exception.ErrorCode;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationInboxQueryUseCase query;
    private final ReadNotificationUseCase command;

    public NotificationController(NotificationInboxQueryUseCase query, ReadNotificationUseCase command) {
        this.query = query;
        this.command = command;
    }

    @GetMapping
    public ApiResponse<NotificationPageResponseVo> getNotifications(
            Principal principal,
            @RequestParam(name = "page", required = false) String page,
            @RequestParam(name = "size", required = false) String size) {
        UUID recipientId = requireRecipient(principal);
        return new ApiResponse<>(NotificationVoMapper.toPageResponseVo(query.getNotifications(
                recipientId, parsePageNumber(page, 0), parsePageNumber(size, 10))));
    }

    @GetMapping("/unread-count")
    public ApiResponse<UnreadCountResponseVo> getUnreadCount(Principal principal) {
        return new ApiResponse<>(new UnreadCountResponseVo(query.getUnreadCount(requireRecipient(principal))));
    }

    @PatchMapping("/{notificationId}/read")
    public ApiResponse<NotificationResponseVo> readNotification(
            Principal principal, @PathVariable("notificationId") String id) {
        UUID recipientId = requireRecipient(principal);
        UUID notificationId = parseUuid(id);
        if (notificationId == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        return new ApiResponse<>(
                NotificationVoMapper.toResponseVo(command.readNotification(recipientId, notificationId)));
    }

    @PostMapping("/read-all")
    public ApiResponse<ReadAllResponseVo> readAll(Principal principal) {
        return new ApiResponse<>(
                NotificationVoMapper.toReadAllResponseVo(command.readAll(requireRecipient(principal))));
    }

    private static UUID requireRecipient(Principal principal) {
        UUID recipientId = principal == null ? null : parseUuid(principal.getName());
        if (recipientId == null) {
            throw new WebRequestException(WebErrorCode.UNAUTHORIZED);
        }
        return recipientId;
    }

    private static UUID parseUuid(String value) {
        if (value == null || value.length() != 36) {
            return null;
        }
        try {
            UUID id = UUID.fromString(value);
            return id.toString().equalsIgnoreCase(value) ? id : null;
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static int parsePageNumber(String value, int defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            throw new WebRequestException(WebErrorCode.VALIDATION_ERROR);
        }
    }
}
