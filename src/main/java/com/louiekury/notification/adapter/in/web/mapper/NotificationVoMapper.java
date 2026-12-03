package com.louiekury.notification.adapter.in.web.mapper;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;

import com.louiekury.notification.adapter.in.web.vo.NotificationPageResponseVo;
import com.louiekury.notification.adapter.in.web.vo.NotificationResponseVo;
import com.louiekury.notification.adapter.in.web.vo.NotificationTargetVo;
import com.louiekury.notification.adapter.in.web.vo.ReadAllResponseVo;
import com.louiekury.notification.application.port.in.dto.NotificationPageResultDto;
import com.louiekury.notification.application.port.in.dto.NotificationResultDto;
import com.louiekury.notification.application.port.in.dto.ReadAllResultDto;

public final class NotificationVoMapper {

    private NotificationVoMapper() {
    }

    public static NotificationPageResponseVo toPageResponseVo(NotificationPageResultDto result) {
        return new NotificationPageResponseVo(
                result.getContent().stream().map(NotificationVoMapper::toResponseVo).toList(),
                result.getPage(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages(),
                result.hasNext());
    }

    public static NotificationResponseVo toResponseVo(NotificationResultDto result) {
        OffsetDateTime readAt = result.getReadAt();
        NotificationTargetVo target = result.getTargetType() == null
                ? null
                : new NotificationTargetVo(result.getTargetType(), result.getTargetId());
        return new NotificationResponseVo(
                result.getNotificationId(),
                result.getType(),
                result.getContent(),
                formatTime(result.getCreatedAt()),
                readAt != null,
                readAt == null ? null : formatTime(readAt),
                target);
    }

    public static ReadAllResponseVo toReadAllResponseVo(ReadAllResultDto result) {
        return new ReadAllResponseVo(
                result.getReadCount(), result.getUnreadCount(), formatTime(result.getProcessedAt()));
    }

    private static String formatTime(OffsetDateTime time) {
        return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(time);
    }
}
