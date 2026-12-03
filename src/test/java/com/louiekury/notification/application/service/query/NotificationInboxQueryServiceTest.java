package com.louiekury.notification.application.service.query;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.louiekury.notification.application.port.in.dto.NotificationPageResultDto;
import com.louiekury.notification.application.port.in.dto.NotificationResultDto;
import com.louiekury.notification.application.port.out.NotificationRepositoryPort;
import com.louiekury.notification.domain.exception.BusinessException;
import com.louiekury.notification.domain.exception.ErrorCode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NotificationInboxQueryServiceTest {

    private static final UUID OWNER = UUID.randomUUID();
    private static final int MAXIMUM_PAGE = Integer.MAX_VALUE;
    private static final int MAXIMUM_SIZE = 50;
    private static final long LAST_PAGE_OFFSET = (long) MAXIMUM_PAGE * MAXIMUM_SIZE;
    private static final NotificationResultDto LAST_ITEM = new NotificationResultDto(
        UUID.randomUUID().toString(), "FOLLOW", "test content", OffsetDateTime.now(ZoneOffset.UTC),
        null, null, null
    );

    @Test
    @DisplayName("최대 페이지 번호를 써도 조회 오프셋과 페이지 수가 오버플로하지 않는다")
    void usesLongOffsetForMaximumPage() {
        var query = new NotificationInboxQueryService(new LargeInbox(LAST_PAGE_OFFSET + 1));
        NotificationPageResultDto result = query.getNotifications(OWNER, MAXIMUM_PAGE, MAXIMUM_SIZE);

        assertEquals(List.of(LAST_ITEM), result.getContent());
        assertEquals(LAST_PAGE_OFFSET + 1, result.getTotalElements());
        assertEquals((long) MAXIMUM_PAGE + 1, result.getTotalPages());
        assertFalse(result.hasNext());
    }

    @Test
    @DisplayName("마지막 페이지 이후를 요청하면 목록은 비고 전체 건수는 유지된다")
    void returnsEmptyContentBeyondLastPage() {
        var query = new NotificationInboxQueryService(new LargeInbox(LAST_PAGE_OFFSET));
        NotificationPageResultDto result = query.getNotifications(OWNER, MAXIMUM_PAGE, MAXIMUM_SIZE);

        assertTrue(result.getContent().isEmpty());
        assertEquals(LAST_PAGE_OFFSET, result.getTotalElements());
        assertEquals(MAXIMUM_PAGE, result.getTotalPages());
        assertFalse(result.hasNext());
    }

    @Test
    @DisplayName("잘못된 페이지 크기는 항상 검증 오류로 반환한다")
    void refusesSizeOutsideContract() {
        var query = new NotificationInboxQueryService(new LargeInbox(0));

        BusinessException error = assertThrows(BusinessException.class, () -> query.getNotifications(OWNER, 0, 51));
        assertEquals(ErrorCode.VALIDATION_ERROR, error.getErrorCode());
    }

    private record LargeInbox(long totalElements) implements NotificationRepositoryPort {

        @Override
        public List<NotificationResultDto> findPage(UUID recipientId, long offset, int size) {
            long end = offset + size;
            return recipientId.equals(OWNER) && offset <= LAST_PAGE_OFFSET && LAST_PAGE_OFFSET < end
                && LAST_PAGE_OFFSET < totalElements ? List.of(LAST_ITEM) : List.of();
        }

        @Override
        public long countNotifications(UUID recipientId) {
            return recipientId.equals(OWNER) ? totalElements : 0;
        }

        @Override
        public long countUnread(UUID recipientId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<NotificationResultDto> findNotification(UUID recipientId, UUID notificationId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void markRead(UUID recipientId, UUID notificationId, LocalDateTime readAt) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Long> findUnreadIds(UUID recipientId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int markRead(UUID recipientId, List<Long> ids, LocalDateTime readAt) {
            throw new UnsupportedOperationException();
        }
    }
}
