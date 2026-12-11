package com.louiekury.notification;

import com.louiekury.notification.adapter.in.web.security.GatewayTestToken;
import com.louiekury.notification.application.port.in.command.CreateCommentNotificationUseCase;
import com.louiekury.notification.application.port.in.command.CreateFollowNotificationUseCase.Result;
import com.louiekury.notification.application.port.in.command.CreateFollowNotificationUseCase;
import com.louiekury.notification.application.port.in.command.ReadNotificationUseCase;
import com.louiekury.notification.application.port.out.NotificationRepositoryPort;
import com.louiekury.notification.application.service.command.PurgeReadNotificationsService;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.MapPropertySource;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static com.louiekury.notification.InboxMysqlFixture.CREATED_AT;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfEnvironmentVariable(named = "NOTIFICATION_TEST_JDBC_URL", matches = ".+")
class InboxHttpIntegrationTest {

    private static final String INBOX = "/api/notifications";
    private static final String COUNT = INBOX + "/unread-count";
    private static final String READ_ALL = INBOX + "/read-all";
    private static final String ACCOUNT_ID_HEADER = "X-Account-Id";
    private static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final HttpClient CLIENT = HttpClient.newHttpClient();
    private static final Instant RETENTION_NOW = Instant.parse("2026-12-06T12:34:56Z");
    private static final LocalDateTime RETENTION_CUTOFF = LocalDateTime.ofInstant(RETENTION_NOW, ZoneOffset.UTC)
        .minusHours(24);

    private static ConfigurableApplicationContext server;
    private static InboxMysqlFixture database;
    private static String httpOrigin;

    private final String reader = UUID.randomUUID().toString();
    private final String other = UUID.randomUUID().toString();

    @BeforeAll
    static void startServer() throws Exception {
        database = InboxMysqlFixture.fromEnvironment();
        database.prepareSchema();
        Map<String, Object> settings = Map.of(
            "server.address", "127.0.0.1",
            "server.port", "0",
            "spring.datasource.url", database.url(),
            "spring.datasource.username", database.user(),
            "spring.datasource.password", database.password(),
            "spring.datasource.hikari.connection-init-sql", "SET SESSION innodb_lock_wait_timeout = 8",
            "eureka.client.enabled", false,
            "notification.stream.max-connections", 3,
            "fixture", "replacement",
            "NOTIFICATION_INTERNAL_TOKEN_SECRET", GatewayTestToken.RAW_SECRET
        );
        server = new SpringApplicationBuilder(
            NotificationApplication.class, InboxMysqlWriteBarrier.class, SseTestDispatchBarrier.class,
            SseTestWriteFailure.class, RetentionTestClock.class)
            .initializers(context -> context.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("inboxHttpIntegration", settings)))
            .run();
        httpOrigin = "http://127.0.0.1:" + server.getEnvironment().getRequiredProperty("local.server.port");
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.close();
        }
    }

    @AfterEach
    void deleteFixtures() throws Exception {
        database.deleteRecipientFixtures(reader, other);
        try (var connection = database.connect();
             var statement = connection.prepareStatement(
                 "DELETE FROM notification_event_receipt WHERE recipient_uuid IN (?, ?)")) {
            statement.setString(1, reader);
            statement.setString(2, other);
            statement.executeUpdate();
        }
    }

    @Test
    @DisplayName("예약 정리는 UTC 24시간 경계부터 읽은 알림을 삭제하고 미읽음과 SSE를 보존한다")
    void scheduledPurgeHonorsReadTimeBoundary() throws Exception {
        String expired = insertRead(reader, RETENTION_CUTOFF.minusSeconds(1));
        String boundary = insertRead(reader, RETENTION_CUTOFF);
        String recent = insertRead(reader, RETENTION_CUTOFF.plusSeconds(1));
        String unread = database.insert(reader, null, CREATED_AT);
        String otherExpired = insertRead(other, RETENTION_CUTOFF.minusHours(1));
        String otherUnread = database.insert(other, null, CREATED_AT);

        assertEquals(4, send("GET", INBOX, reader).success().path("totalElements").asInt());
        assertEquals(2, send("GET", INBOX, other).success().path("totalElements").asInt());
        assertEquals(1, unreadCount(reader));
        assertEquals(1, unreadCount(other));

        var scheduledTasks = server.getBean(ScheduledTaskHolder.class).getScheduledTasks();
        assertEquals(1, scheduledTasks.size());
        var task = assertInstanceOf(FixedDelayTask.class, scheduledTasks.iterator().next().getTask());
        assertEquals(Duration.ofHours(1), task.getInitialDelayDuration());
        assertEquals(Duration.ofHours(1), task.getIntervalDuration());

        try (var stream = SseTestStream.open(httpOrigin, reader, Instant.now().plusSeconds(6), null)) {
            task.getRunnable().run();
            stream.assertQuiet();
            stream.assertEnd(8);
        }

        send("PATCH", readPath(expired), reader).assertError(404, "NOT_FOUND");
        send("PATCH", readPath(boundary), reader).assertError(404, "NOT_FOUND");
        send("PATCH", readPath(otherExpired), other).assertError(404, "NOT_FOUND");
        assertEquals(List.of(unread, recent), inboxIds(reader));
        assertEquals(List.of(otherUnread), inboxIds(other));
        assertEquals(RETENTION_CUTOFF.plusSeconds(1), database.readAt(recent));
        assertNull(database.readAt(unread));
        assertEquals(1, unreadCount(reader));
        assertEquals(1, unreadCount(other));
        assertEquals(0, purgeService().purgeExpired());
    }

    @Test
    @DisplayName("겹치는 두 정리 실행이 500건을 넘는 삭제 대상만 중복 집계 없이 처리한다")
    void concurrentPurgeProcessesMultipleBatches() throws Exception {
        String first = insertRead(reader, RETENTION_CUTOFF.minusHours(1));
        for (int row = 0; row < 500; row++) {
            insertRead(reader, RETENTION_CUTOFF);
        }
        String recent = insertRead(reader, RETENTION_CUTOFF.plusSeconds(1));
        String unread = database.insert(reader, null, CREATED_AT);

        CompletableFuture<Long> firstPurge;
        CompletableFuture<Long> secondPurge;
        try (var lock = database.connect()) {
            lock.setAutoCommit(false);
            database.lock(lock, first);
            firstPurge = CompletableFuture.supplyAsync(purgeService()::purgeExpired);
            secondPurge = CompletableFuture.supplyAsync(purgeService()::purgeExpired);
            database.awaitRowLockRequests(2);
            lock.rollback();
        }

        assertEquals(501L, firstPurge.get(20, TimeUnit.SECONDS) + secondPurge.get(20, TimeUnit.SECONDS));
        assertEquals(List.of(unread, recent), inboxIds(reader));
        assertEquals(0, purgeService().purgeExpired());
    }

    @Test
    @DisplayName("삭제 중 잠금 시간 초과가 발생하면 배치를 롤백하고 재실행으로 정리한다")
    void retriesPurgeAfterBatchLockTimeout() throws Exception {
        String first = insertRead(reader, RETENTION_CUTOFF.minusSeconds(1));
        String blocked = insertRead(reader, RETENTION_CUTOFF);
        String unread = database.insert(reader, null, CREATED_AT);

        try (var lock = database.connect()) {
            lock.setAutoCommit(false);
            database.lock(lock, blocked);
            var failure = assertThrows(DataAccessException.class, purgeService()::purgeExpired);
            assertEquals(1205, assertInstanceOf(SQLException.class, failure.getMostSpecificCause()).getErrorCode());
            assertEquals(RETENTION_CUTOFF.minusSeconds(1), database.readAt(first));
            assertEquals(RETENTION_CUTOFF, database.readAt(blocked));
            lock.rollback();
        }

        assertEquals(2, purgeService().purgeExpired());
        assertEquals(List.of(unread), inboxIds(reader));
        assertEquals(1, unreadCount(reader));
    }

    private String insertRead(String recipient, LocalDateTime readAt) throws SQLException {
        String id = database.insert(recipient, null, CREATED_AT);
        database.setReadAt(id, readAt);
        return id;
    }

    @Test
    @DisplayName("댓글과 팔로우의 행위자, 수신자, 문구, 이동 대상과 미읽음 생성 시각을 저장한다")
    void storesCommentAndFollowFields() throws SQLException {
        var comments = server.getBean(CreateCommentNotificationUseCase.class);
        var follows = server.getBean(CreateFollowNotificationUseCase.class);
        UUID actor = UUID.fromString(other);
        UUID recipient = UUID.fromString(reader);
        UUID commentEvent = UUID.randomUUID();
        UUID followEvent = UUID.randomUUID();
        UUID post = UUID.randomUUID();

        assertEquals(
            CreateCommentNotificationUseCase.Result.CREATED,
            comments.create(commentEvent, post, actor, recipient, false)
        );
        assertEquals(Result.CREATED, follows.create(followEvent, actor, recipient));

        String sql = """
            SELECT uuid, event_id, actor_uuid, type, title, content, target_type, target_uuid, read_at, created_at
            FROM notification WHERE recipient_uuid = ? ORDER BY type
            """;
        try (
            var connection = database.connect();
            var query = connection.prepareStatement(sql)
        ) {
            query.setString(1, reader);
            try (var rows = query.executeQuery()) {
                assertTrue(rows.next());
                UUID commentId = UUID.fromString(rows.getString("uuid"));
                assertEquals(commentEvent.toString(), rows.getString("event_id"));
                assertEquals(other, rows.getString("actor_uuid"));
                assertEquals("COMMENT", rows.getString("type"));
                assertEquals("새 댓글", rows.getString("title"));
                assertEquals("게시글에 새 댓글이 달렸습니다.", rows.getString("content"));
                assertEquals("POST", rows.getString("target_type"));
                assertEquals(post.toString(), rows.getString("target_uuid"));
                assertNull(rows.getObject("read_at"));
                LocalDateTime expected = LocalDateTime.ofInstant(RETENTION_NOW, ZoneOffset.UTC);
                assertEquals(expected, rows.getObject("created_at", LocalDateTime.class));

                assertTrue(rows.next());
                UUID followId = UUID.fromString(rows.getString("uuid"));
                assertFalse(commentId.equals(followId));
                assertEquals(followEvent.toString(), rows.getString("event_id"));
                assertEquals(other, rows.getString("actor_uuid"));
                assertEquals("FOLLOW", rows.getString("type"));
                assertEquals("새 팔로워", rows.getString("title"));
                assertEquals("새 팔로워가 있습니다.", rows.getString("content"));
                assertNull(rows.getString("target_type"));
                assertNull(rows.getString("target_uuid"));
                assertNull(rows.getObject("read_at"));
                assertEquals(expected, rows.getObject("created_at", LocalDateTime.class));
                assertFalse(rows.next());
            }
        }
    }

    @Test
    @DisplayName("동일 이벤트가 동시에 도착해도 수신자마다 알림과 중복 기록을 한 건씩 저장한다")
    void deduplicatesConcurrentDeliveriesPerRecipient() throws Exception {
        var follows = server.getBean(CreateFollowNotificationUseCase.class);
        var transactions = new TransactionTemplate(server.getBean(PlatformTransactionManager.class));
        UUID event = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        UUID recipient = UUID.fromString(reader);

        var duplicate = transactions.execute(status -> {
            assertEquals(Result.CREATED, follows.create(event, actor, recipient));
            var retry = CompletableFuture.supplyAsync(() -> follows.create(event, actor, recipient));
            assertDoesNotThrow(() -> database.awaitRowLockRequests("notification_event_receipt", 1));
            return retry;
        });
        assertNotNull(duplicate);
        assertEquals(Result.ALREADY_EXISTS, duplicate.get(10, TimeUnit.SECONDS));
        assertEquals(Result.CREATED, follows.create(event, actor, UUID.fromString(other)));
        for (String account : List.of(reader, other)) {
            assertEquals(1, receiptCount(account, event));
            assertEquals(1, inboxIds(account).size());
        }
    }

    @Test
    @DisplayName("팔로우는 첫 커밋과 재팔로우에만 수신자에게 전송하고 읽음과 정리 이력을 보존한다")
    void createsFollowOnceAndSignalsOnlyAfterCommit() throws Exception {
        var follows = server.getBean(CreateFollowNotificationUseCase.class);
        var transactions = new TransactionTemplate(server.getBean(PlatformTransactionManager.class));
        UUID event = UUID.randomUUID();
        UUID actor = UUID.fromString(other);
        UUID recipient = UUID.fromString(reader);
        Instant expiry = Instant.now().plusSeconds(10);
        try (
            var stream = SseTestStream.open(httpOrigin, reader, expiry, null);
            var outsider = SseTestStream.open(httpOrigin, other, expiry, null)
        ) {
            assertEquals(Result.SELF_FOLLOW, follows.create(event, recipient, recipient));
            assertEquals(0, receiptCount(reader, event));
            assertEquals(0, unreadCount(reader));
            stream.assertQuiet();

            transactions.executeWithoutResult(status -> {
                assertEquals(Result.CREATED, follows.create(event, actor, recipient));
                assertDoesNotThrow(stream::assertQuiet);
            });
            stream.assertChange();
            assertEquals(1, receiptCount(reader, event));
            assertEquals(1, unreadCount(reader));
            assertEquals(0, unreadCount(other));
            var row = send("GET", INBOX, reader).success().path("content").get(0);
            assertEquals("FOLLOW", row.path("type").asString());
            assertTrue(row.path("target").isNull());
            assertTrue(row.path("readAt").isNull());
            String id = row.path("notificationId").asString();
            send("PATCH", readPath(id), reader).success();
            stream.assertChange();
            var firstRead = database.readAt(id);
            assertNotNull(firstRead);
            assertEquals(Result.ALREADY_EXISTS, follows.create(event, actor, recipient));
            assertEquals(List.of(id), inboxIds(reader));
            assertEquals(firstRead, database.readAt(id));
            assertEquals(0, unreadCount(reader));
            stream.assertQuiet();

            UUID next = UUID.randomUUID();
            assertEquals(Result.CREATED, follows.create(next, actor, recipient));
            stream.assertChange();
            assertEquals(1, receiptCount(reader, next));
            assertEquals(2, inboxIds(reader).size());
            assertEquals(1, unreadCount(reader));
            database.setReadAt(id, RETENTION_CUTOFF);
            assertEquals(1, purgeService().purgeExpired());
            assertEquals(Result.ALREADY_EXISTS, follows.create(event, actor, recipient));
            assertEquals(1, inboxIds(reader).size());
            assertFalse(inboxIds(reader).contains(id));
            stream.assertQuiet();
            outsider.assertQuiet();
            stream.assertEnd(10);
            outsider.assertEnd(3);
        }
    }

    @Test
    @DisplayName("팔로우 롤백과 저장 실패 시 중복 기록과 SSE가 없고 같은 이벤트를 재시도할 수 있다")
    void rollsBackFollowReceiptAndSignal() throws Exception {
        var follows = server.getBean(CreateFollowNotificationUseCase.class);
        UUID event = UUID.randomUUID();
        UUID actor = UUID.fromString(other);
        UUID recipient = UUID.fromString(reader);
        try (var stream = SseTestStream.open(httpOrigin, reader, Instant.now().plusSeconds(6), null)) {
            var transactions = new TransactionTemplate(server.getBean(PlatformTransactionManager.class));
            transactions.executeWithoutResult(status -> {
                assertEquals(Result.CREATED, follows.create(event, actor, recipient));
                status.setRollbackOnly();
            });
            assertEquals(0, receiptCount(reader, event));
            assertTrue(inboxIds(reader).isEmpty());
            stream.assertQuiet();

            // 중복 기록 없이 알림만 남겨 두면 두 번째 INSERT에서 유일 키 충돌이 발생한다.
            String existing;
            try (var connection = database.connect()) {
                existing = database.insertNotification(connection, reader, null, CREATED_AT, event.toString());
            }
            assertThrows(DataAccessException.class, () -> follows.create(event, actor, recipient));
            assertEquals(0, receiptCount(reader, event));
            assertEquals(List.of(existing), inboxIds(reader));
            stream.assertQuiet();

            database.deleteRecipientFixtures(reader, other);
            assertEquals(Result.CREATED, follows.create(event, actor, recipient));
            stream.assertChange();
            assertEquals(1, receiptCount(reader, event));
            assertEquals(1, inboxIds(reader).size());
            assertEquals(1, unreadCount(reader));
            stream.assertEnd(6);
        }
    }

    @Test
    @DisplayName("답글 저장을 롤백하면 이력과 SSE가 남지 않고 같은 이벤트를 다시 저장할 수 있다")
    void rollsBackReplyAndSignalsOnlyOnCommittedRetry() throws Exception {
        var comments = server.getBean(CreateCommentNotificationUseCase.class);
        var transactions = new TransactionTemplate(server.getBean(PlatformTransactionManager.class));
        UUID event = UUID.randomUUID();
        UUID post = UUID.randomUUID();
        UUID actor = UUID.fromString(other);
        UUID recipient = UUID.fromString(reader);
        try (var stream = SseTestStream.open(httpOrigin, reader, Instant.now().plusSeconds(8), null)) {
            transactions.executeWithoutResult(status -> {
                assertEquals(CreateCommentNotificationUseCase.Result.CREATED,
                    comments.create(event, post, actor, recipient, true));
                status.setRollbackOnly();
            });
            assertEquals(0, receiptCount(reader, event));
            assertTrue(inboxIds(reader).isEmpty());
            stream.assertQuiet();

            transactions.executeWithoutResult(status -> {
                assertEquals(CreateCommentNotificationUseCase.Result.CREATED,
                    comments.create(event, post, actor, recipient, true));
                assertDoesNotThrow(stream::assertQuiet);
            });
            stream.assertChange();
            assertEquals(1, receiptCount(reader, event));
            assertEquals(1, unreadCount(reader));
            var rows = send("GET", INBOX, reader).success().path("content");
            assertEquals(1, rows.size());
            assertEquals("REPLY", rows.get(0).path("type").asString());
            var target = rows.get(0).path("target");
            assertEquals("POST", target.path("type").asString());
            assertEquals(post.toString(), target.path("id").asString());
            stream.assertQuiet();
        }
    }

    private static int receiptCount(String recipient, UUID event) throws SQLException {
        try (
            var connection = database.connect();
            var query = connection.prepareStatement(
                """
                SELECT COUNT(*) FROM notification_event_receipt WHERE recipient_uuid = ? AND event_id = ?
                """
            )
        ) {
            query.setString(1, recipient);
            query.setString(2, event.toString());
            try (var rows = query.executeQuery()) {
                assertTrue(rows.next());
                return rows.getInt(1);
            }
        }
    }

    private static List<String> inboxIds(String recipient) {
        var content = send("GET", INBOX, recipient).success().path("content");
        List<String> ids = new ArrayList<>();
        for (var row : content) {
            ids.add(row.path("notificationId").asString());
        }
        return ids;
    }

    private static PurgeReadNotificationsService purgeService() {
        return server.getBean(PurgeReadNotificationsService.class);
    }

    static class RetentionTestClock {
        @Bean
        @Primary
        Clock fixedRetentionClock() {
            return Clock.fixed(RETENTION_NOW, ZoneOffset.UTC);
        }
    }

    @Test
    @DisplayName("실제 저장소는 일반 오프셋과 정수 경계 전후의 긴 오프셋을 처리한다")
    void handlesLongOffsetsAcrossIntegerBoundary() throws SQLException {
        var repository = server.getBean(NotificationRepositoryPort.class);
        UUID recipient = UUID.fromString(reader);
        String older = database.insert(reader, null, CREATED_AT);
        database.insert(reader, null, CREATED_AT.plusSeconds(1));
        database.insert(other, null, CREATED_AT.plusSeconds(2));

        var page = repository.findPage(recipient, 1L, 2);
        assertEquals(1, page.size());
        assertEquals(older, page.get(0).getNotificationId());
        long boundary = Integer.MAX_VALUE;
        assertTrue(repository.findPage(recipient, boundary - 1, 2).isEmpty());
        assertTrue(repository.findPage(recipient, boundary, 2).isEmpty());
        assertTrue(repository.findPage(recipient, boundary + 1, 2).isEmpty());
        assertTrue(repository.findPage(recipient, boundary * 50, 50).isEmpty());
    }

    @Test
    @DisplayName("계정별 목록과 숫자를 격리하고 동시각 순서와 페이지 경계를 반환한다")
    void returnsOnlyRecipientNotificationsInStableOrder() throws Exception {
        String older = database.insert(reader, null, CREATED_AT);
        String lowerId = database.insert(reader, null, CREATED_AT.plusHours(1));
        String targetId = UUID.randomUUID().toString();
        String higherId = database.insert(reader, targetId, CREATED_AT.plusHours(1));
        String otherId = database.insert(other, null, CREATED_AT.plusHours(2));

        JsonNode result = send("GET", INBOX + "?recipientId=" + other, reader).success();
        assertFields(result, "content", "page", "size", "totalElements", "totalPages", "hasNext");
        assertEquals(0, result.path("page").asInt());
        assertEquals(10, result.path("size").asInt());
        assertEquals(3, result.path("totalElements").asInt());
        assertEquals(1, result.path("totalPages").asInt());
        assertFalse(result.path("hasNext").asBoolean());
        JsonNode rows = result.path("content");
        assertEquals(3, rows.size());
        assertEquals(higherId, rows.get(0).path("notificationId").asString());
        assertEquals(lowerId, rows.get(1).path("notificationId").asString());
        assertEquals(older, rows.get(2).path("notificationId").asString());

        JsonNode newest = rows.get(0);
        assertFields(newest, "notificationId", "type", "content", "createdAt", "read", "readAt", "target");
        assertEquals("FOLLOW", newest.path("type").asString());
        assertEquals("test content", newest.path("content").asString());
        assertEquals(CREATED_AT.plusHours(1).atOffset(ZoneOffset.UTC), parseOffset(newest, "createdAt"));
        assertFalse(newest.path("read").asBoolean());
        assertTrue(newest.path("readAt").isNull());
        assertFields(newest.path("target"), "type", "id");
        assertEquals("PROFILE", newest.path("target").path("type").asString());
        assertEquals(targetId, newest.path("target").path("id").asString());
        assertTrue(rows.get(1).path("target").isNull());

        JsonNode firstPage = send("GET", INBOX + "?page=0&size=2", reader).success();
        assertEquals(2, firstPage.path("content").size());
        assertEquals(2, firstPage.path("totalPages").asInt());
        assertTrue(firstPage.path("hasNext").asBoolean());
        JsonNode lastPage = send("GET", INBOX + "?page=1&size=2", reader).success();
        assertEquals(older, lastPage.path("content").get(0).path("notificationId").asString());
        assertFalse(lastPage.path("hasNext").asBoolean());
        JsonNode emptyPage = send("GET", INBOX + "?page=2&size=2", reader).success();
        assertEquals(0, emptyPage.path("content").size());
        assertEquals(3, emptyPage.path("totalElements").asInt());
        JsonNode otherPage = send("GET", INBOX, other).success();
        assertEquals(1, otherPage.path("content").size());
        assertEquals(otherId, otherPage.path("content").get(0).path("notificationId").asString());
        assertEquals(3, unreadCount(reader));
        assertEquals(1, unreadCount(other));
    }

    @ParameterizedTest
    @ValueSource(strings = {"page=-1", "page=abc", "size=0", "size=51"})
    @DisplayName("유효하지 않은 페이지 쿼리를 받으면 400을 반환한다")
    void rejectsInvalidPageParameters(String query) {
        send("GET", INBOX + "?" + query, reader).assertError(400, "VALIDATION_ERROR");
    }

    @Test
    @DisplayName("Gateway 신원이 없거나 계정이 UUID가 아니면 네 API 모두 401을 반환한다")
    void refusesUnauthenticatedRequests() {
        String read = readPath(UUID.randomUUID().toString());
        for (String subject : List.of("", "not-a-uuid")) {
            String principal = subject.isEmpty() ? null : subject;
            send("GET", INBOX + "?recipientId=" + reader, principal).assertError(401, "UNAUTHORIZED");
            send("GET", COUNT, principal).assertError(401, "UNAUTHORIZED");
            send("PATCH", read, principal).assertError(401, "UNAUTHORIZED");
            send("POST", READ_ALL, principal).assertError(401, "UNAUTHORIZED");
        }
    }

    @Test
    @DisplayName("토큰 또는 계정 헤더가 누락·중복·불일치하면 같은 401을 반환하고 읽음 상태를 보존한다")
    void rejectsAmbiguousGatewayIdentityWithoutUpdatingNotification() throws Exception {
        String id = database.insert(reader, null, CREATED_AT);
        String path = readPath(id);
        String token = GatewayTestToken.forAccount(reader);
        Reply expected = send("PATCH", path, null);
        expected.assertError(401, "UNAUTHORIZED");

        List<HttpRequest.Builder> requests = List.of(
            request("PATCH", path).header(ACCOUNT_ID_HEADER, reader),
            request("PATCH", path).header(INTERNAL_TOKEN_HEADER, token),
            request("PATCH", path).headers(ACCOUNT_ID_HEADER, other, INTERNAL_TOKEN_HEADER, token),
            request("PATCH", path).headers(ACCOUNT_ID_HEADER, reader, INTERNAL_TOKEN_HEADER, token)
                .header(ACCOUNT_ID_HEADER, reader),
            request("PATCH", path).headers(ACCOUNT_ID_HEADER, reader, INTERNAL_TOKEN_HEADER, token)
                .header(INTERNAL_TOKEN_HEADER, token),
            request("PATCH", path).headers(ACCOUNT_ID_HEADER, reader, "Authorization", "Bearer " + token),
            request("PATCH", path).header("X-Notification-Test-Principal", reader)
        );
        for (HttpRequest.Builder candidate : requests) {
            Reply actual = sendAsync(candidate).join();
            actual.assertError(401, "UNAUTHORIZED");
            assertEquals(expected.body(), actual.body());
        }
        assertNull(database.readAt(id));
    }

    @Test
    @DisplayName("타인 알림과 없는 알림의 개별 읽음 오류가 동일하다")
    void returnsSameErrorForForeignAndMissingNotifications() throws Exception {
        String otherId = database.insert(other, null, CREATED_AT);
        Reply foreign = send("PATCH", readPath(otherId), reader);
        Reply missing = send("PATCH", readPath(UUID.randomUUID().toString()), reader);
        foreign.assertError(404, "NOT_FOUND");
        missing.assertError(404, "NOT_FOUND");
        assertEquals(missing.body(), foreign.body());
        assertNull(database.readAt(otherId));
    }

    @Test
    @DisplayName("개별 읽음 요청이 겹치거나 반복돼도 최초 읽음 시각을 보존한다")
    void preservesFirstReadTimeAcrossConcurrentAndRepeatedRequests() throws Exception {
        String id = database.insert(reader, null, CREATED_AT);
        String path = readPath(id);
        CompletableFuture<Reply> first;
        CompletableFuture<Reply> second;
        try (Connection holder = database.connect()) {
            holder.setAutoCommit(false);
            database.lock(holder, id);
            first = sendAsync("PATCH", path, reader);
            second = sendAsync("PATCH", path, reader);
            database.awaitRowLockRequests(2);
            holder.commit();
        }

        JsonNode firstRead = first.join().success();
        assertTrue(firstRead.path("read").asBoolean());
        OffsetDateTime readAt = parseOffset(firstRead, "readAt");
        assertEquals(readAt, parseOffset(second.join().success(), "readAt"));
        assertEquals(readAt.toLocalDateTime(), database.readAt(id));
        while (!Instant.now().isAfter(readAt.toInstant().plusSeconds(1))) {
            Thread.sleep(25);
        }
        assertEquals(readAt, parseOffset(send("PATCH", path, reader).success(), "readAt"));
        assertEquals(0, unreadCount(reader));
    }

    @Test
    @DisplayName("겹치는 두 모두 읽음과 개별 읽음에서 한 행을 둘 이상 집계하지 않는다")
    void countsEachRowAtMostOnceAcrossConcurrentReads() throws Exception {
        String id = database.insert(reader, null, CREATED_AT);
        String otherId = database.insert(other, null, CREATED_AT);
        CompletableFuture<Reply> first;
        CompletableFuture<Reply> second;
        try (Connection holder = database.connect()) {
            holder.setAutoCommit(false);
            database.lock(holder, id);
            first = sendAsync("POST", READ_ALL, reader);
            second = sendAsync("POST", READ_ALL, reader);
            database.awaitRowLockRequests(2);
            holder.commit();
        }
        assertEquals(1, first.join().success().path("readCount").asInt()
            + second.join().success().path("readCount").asInt());
        assertEquals(0, unreadCount(reader));
        assertEquals(1, unreadCount(other));

        String anotherId = database.insert(reader, null, CREATED_AT);
        CompletableFuture<Reply> readAll;
        CompletableFuture<Reply> readOne;
        try (Connection holder = database.connect()) {
            holder.setAutoCommit(false);
            database.lock(holder, anotherId);
            readOne = sendAsync("PATCH", readPath(anotherId), reader);
            database.awaitRowLockRequests(1);
            readAll = sendAsync("POST", READ_ALL, reader);
            database.awaitRowLockRequests(2);
            holder.commit();
        }
        OffsetDateTime fromIndividual = parseOffset(readOne.join().success(), "readAt");
        assertEquals(fromIndividual.toLocalDateTime(), database.readAt(anotherId));
        JsonNode result = readAll.join().success();
        assertTrue(result.path("readCount").asInt() <= 1);
        assertEquals(0, result.path("unreadCount").asInt());
        assertEquals(0, send("POST", READ_ALL, reader).success().path("readCount").asInt());
        assertNull(database.readAt(otherId));
    }

    @Test
    @DisplayName("모두 읽음이 대기하는 동안 커밋된 신규 행은 ID 할당 순서와 무관하게 미읽음이다")
    void marksOnlyRowsVisibleWhenReadAllBegins() throws Exception {
        CompletableFuture<Reply> pendingRequest;
        String initiallyVisible;
        String earlierId;
        String laterId;
        try (Connection pendingInsert = database.connect(); Connection holder = database.connect()) {
            pendingInsert.setAutoCommit(false);
            earlierId = database.insert(pendingInsert, reader, null, CREATED_AT);
            long pendingId = database.rowId(pendingInsert, earlierId);
            initiallyVisible = database.insert(reader, null, CREATED_AT);
            holder.setAutoCommit(false);
            assertTrue(pendingId < database.lock(holder, initiallyVisible));

            pendingRequest = sendAsync("POST", READ_ALL, reader);
            database.awaitRowLockRequests(1);
            pendingInsert.commit();
            laterId = database.insert(reader, null, CREATED_AT.plusHours(1));
            holder.commit();
        }

        JsonNode result = pendingRequest.join().success();
        assertFields(result, "readCount", "unreadCount", "processedAt");
        assertEquals(1, result.path("readCount").asInt());
        assertEquals(2, result.path("unreadCount").asInt());
        assertNotNull(parseOffset(result, "processedAt"));
        assertNotNull(database.readAt(initiallyVisible));
        assertNull(database.readAt(earlierId));
        assertNull(database.readAt(laterId));
        assertEquals(2, unreadCount(reader));
        JsonNode rows = send("GET", INBOX, reader).success().path("content");
        assertEquals(3, rows.size());
        assertEquals(laterId, rows.get(0).path("notificationId").asString());
        assertFalse(rows.get(0).path("read").asBoolean());
        assertEquals(initiallyVisible, rows.get(1).path("notificationId").asString());
        assertTrue(rows.get(1).path("read").asBoolean());
        assertEquals(earlierId, rows.get(2).path("notificationId").asString());
        assertFalse(rows.get(2).path("read").asBoolean());
    }

    @Test
    @DisplayName("모두 읽음 중 DB 쓰기가 실패하면 읽음 행을 남기지 않고 재시도할 수 있다")
    void doesNotPersistReadMarksWhenDatabaseWriteFails() throws Exception {
        String first;
        String last;
        try (Connection seed = database.connect()) {
            seed.setAutoCommit(false);
            first = database.insert(seed, reader, null, CREATED_AT);
            for (int row = 1; row < 500; row++) {
                database.insert(seed, reader, null, CREATED_AT);
            }
            last = database.insert(seed, reader, null, CREATED_AT);
            seed.commit();
        }

        InboxMysqlWriteBarrier barrier = server.getBean(InboxMysqlWriteBarrier.class);
        try (InboxMysqlWriteBarrier.Gate gate = barrier.pauseFirstBulkWrite(UUID.fromString(reader));
             Connection holder = database.connect();
             Connection observer = database.connect()) {
            CompletableFuture<Reply> pending = sendAsync("POST", READ_ALL, reader);
            assertTrue(gate.awaitFirstWrite(), "The first write batch must execute before the failure");
            holder.setAutoCommit(false);
            database.lock(holder, last);

            observer.setTransactionIsolation(Connection.TRANSACTION_READ_UNCOMMITTED);
            assertNotNull(database.readAt(observer, first), "The first write batch must execute before the failure");
            gate.close();
            database.awaitRowLockRequests(1);
            Reply result = pending.join();
            assertTrue(result.status() >= 500 && result.status() < 600);
            holder.rollback();
        }

        assertNull(database.readAt(first));
        assertNull(database.readAt(last));
        assertEquals(501, unreadCount(reader));
        JsonNode retried = send("POST", READ_ALL, reader).success();
        assertEquals(501, retried.path("readCount").asInt());
        assertEquals(0, retried.path("unreadCount").asInt());
    }

    @Test
    @DisplayName("커밋된 읽음 변경만 같은 수신자의 모든 SSE 연결에 한 번 전달한다")
    void sendsCommittedReadChangesOnlyToRecipientStreams() throws Exception {
        String id = database.insert(reader, null, CREATED_AT);
        database.insert(reader, null, CREATED_AT);
        String foreign = database.insert(other, null, CREATED_AT);
        Instant expiry = Instant.now().plusSeconds(18);
        try (var first = SseTestStream.open(httpOrigin, reader, expiry, null);
             var second = SseTestStream.open(httpOrigin, reader, expiry, null);
             var outsider = SseTestStream.open(httpOrigin, other, expiry, null)) {
            sendAsync(request("GET", SseTestStream.PATH).header("Accept", "text/event-stream"))
                .join().assertError(401, "UNAUTHORIZED");
            sendAsync(request("GET", SseTestStream.PATH).headers("Accept", "text/event-stream",
                ACCOUNT_ID_HEADER, reader, INTERNAL_TOKEN_HEADER, GatewayTestToken.forAccount(reader)))
                .join().assertError(503, "NOTIFICATION_STREAM_UNAVAILABLE");

            var transactions = new TransactionTemplate(server.getBean(PlatformTransactionManager.class));
            transactions.executeWithoutResult(status -> {
                server.getBean(ReadNotificationUseCase.class).readNotification(UUID.fromString(reader), UUID.fromString(id));
                status.setRollbackOnly();
            });
            assertEquals(2, unreadCount(reader));
            first.assertQuiet();
            second.assertQuiet();

            try (Connection holder = database.connect()) {
                holder.setAutoCommit(false);
                database.lock(holder, id);
                var readOne = sendAsync("PATCH", readPath(id), reader);
                var readTwo = sendAsync("PATCH", readPath(id), reader);
                database.awaitRowLockRequests(2);
                first.assertQuiet();
                holder.commit();
                readOne.join().success();
                readTwo.join().success();
            }
            first.assertChange();
            second.assertChange();
            send("PATCH", readPath(id), reader).success();
            send("PATCH", readPath(foreign), reader).assertError(404, "NOT_FOUND");
            first.assertQuiet();
            second.assertQuiet();
            assertEquals(1, unreadCount(reader));

            assertEquals(1, send("POST", READ_ALL, reader).success().path("readCount").asInt());
            first.assertChange();
            second.assertChange();
            assertEquals(0, send("POST", READ_ALL, reader).success().path("readCount").asInt());
            assertEquals(0, unreadCount(reader));
            first.assertQuiet();
            second.assertQuiet();
            outsider.assertQuiet();
            assertEquals(database.unreadCount(reader), unreadCount(reader));
            assertEquals(1, database.unreadCount(other));
            assertEquals(database.unreadCount(other), unreadCount(other));
            first.assertEnd(18);
            second.assertEnd(3);
            outsider.assertEnd(3);
        }
    }

    @Test
    @DisplayName("30초 유지 주석과 토큰 만료를 관측하고 재구독 후 목록과 미읽음 수를 복구한다")
    void keepsStreamAliveUntilExpiryAndReconnectsWithoutReplay() throws Exception {
        String connectedId = database.insert(reader, null, CREATED_AT);
        Instant expiry = Instant.now().plusSeconds(60).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        String token = GatewayTestToken.forAccountUntil(reader, expiry);
        try (var original = SseTestStream.open(httpOrigin, reader, expiry, null)) {
            long connected = System.nanoTime();
            SseTestStream.open(httpOrigin, reader, expiry, null).close();
            send("PATCH", readPath(connectedId), reader).success();
            original.assertChange();
            original.assertComment(34);
            assertTrue(Duration.ofNanos(System.nanoTime() - connected).toSeconds() >= 27);
            original.assertEnd(33);
            assertFalse(Instant.now().isBefore(expiry.minusSeconds(1)));
        }
        sendAsync(request("GET", SseTestStream.PATH).headers("Accept", "text/event-stream",
            ACCOUNT_ID_HEADER, reader, INTERNAL_TOKEN_HEADER, token)).join().assertError(401, "UNAUTHORIZED");
        String id = database.insert(reader, null, CREATED_AT);
        send("PATCH", readPath(id), reader).success();
        database.insert(reader, null, CREATED_AT.plusHours(1));
        try (var resumed = SseTestStream.open(httpOrigin, reader, Instant.now().plusSeconds(4), "offline")) {
            resumed.assertQuiet();
            assertEquals(1, unreadCount(reader));
            assertEquals(database.unreadCount(reader), unreadCount(reader));
            assertEquals(3, send("GET", INBOX, reader).success().path("content").size());
            resumed.assertEnd(6);
        }
    }

    @Test
    @DisplayName("MVC 초기화가 토큰 만료를 넘기면 대기 중이던 업무 신호와 개설 주석을 전송하지 않는다")
    void discardsQueuedFramesWhenDispatchIsDelayedPastExpiry() throws Exception {
        var gate = server.getBean(SseTestDispatchBarrier.class).register();
        Instant expiry = Instant.now().plusSeconds(3).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        var pending = delayedStream(gate, expiry);
        try {
            assertTrue(gate.waiting().await(4, TimeUnit.SECONDS));
            String id = database.insert(reader, null, CREATED_AT);
            send("PATCH", readPath(id), reader).success();
            Thread.sleep(Math.max(0, Duration.between(Instant.now(), expiry).toMillis()) + 100);
        } finally {
            gate.release().countDown();
        }
        assertStreamError(pending.get(6, TimeUnit.SECONDS), 401, "UNAUTHORIZED");
        assertEquals(0, database.unreadCount(reader));
    }

    @Test
    @DisplayName("응답을 시작하기 전에 변경 큐가 가득 차면 JSON 503을 반환한다")
    void rejectsQueueOverflowBeforeOpeningStream() throws Exception {
        var gate = server.getBean(SseTestDispatchBarrier.class).register();
        var pending = delayedStream(gate, Instant.now().plusSeconds(55));
        try {
            assertTrue(gate.waiting().await(4, TimeUnit.SECONDS));
            commitReadsToFillQueue();
        } finally {
            gate.release().countDown();
        }
        assertStreamError(pending.get(6, TimeUnit.SECONDS), 503, "NOTIFICATION_STREAM_UNAVAILABLE");
        assertEquals(0, database.unreadCount(reader));
    }

    @Test
    @DisplayName("한 스트림의 실제 출력 쓰기가 실패해도 다른 연결과 DB를 보존하고 슬롯을 회수한다")
    void releasesOnlyFailedWriterAndKeepsOtherConnectionsDelivering() throws Exception {
        var fault = server.getBean(SseTestWriteFailure.class).register();
        Instant expiry = Instant.now().plusSeconds(16);
        try (var broken = SseTestStream.open(httpOrigin, reader, expiry, null, SseTestWriteFailure.HEADER, fault.key());
             var healthy = SseTestStream.open(httpOrigin, reader, expiry, null);
             var outsider = SseTestStream.open(httpOrigin, other, expiry, null)) {
            fault.armed().set(true);
            String id = database.insert(reader, null, CREATED_AT);
            send("PATCH", readPath(id), reader).success();
            assertTrue(fault.failed().await(3, TimeUnit.SECONDS), "Expected IOException on servlet output");
            healthy.assertChange();
            broken.assertDisconnected(4);
            assertNotNull(database.readAt(id));
            try (var replacement = SseTestStream.open(httpOrigin, reader, expiry, null)) {
                String another = database.insert(reader, null, CREATED_AT);
                send("PATCH", readPath(another), reader).success();
                replacement.assertChange();
                healthy.assertChange();
                outsider.assertQuiet();
                replacement.assertEnd(16);
            }
        }
    }

    @Test
    @DisplayName("첫 본문 쓰기 지연 중 큐가 포화되면 실제 헤더 커밋 여부에 맞춰 종료한다")
    void handlesOverflowAtFirstWriteAccordingToServletCommit() throws Exception {
        var first = server.getBean(SseTestWriteFailure.class).pauseFirstWrite();
        var pending = streamWithOutputBarrier(first);
        try {
            assertTrue(first.entered().await(5, TimeUnit.SECONDS), "The first output write did not start");
            commitReadsToFillQueue();
        } finally {
            first.release().countDown();
        }
        var response = pending.get(6, TimeUnit.SECONDS);
        boolean committed = first.committed().get();
        System.out.printf("SSE first body write: servlet committed=%s, final HTTP status=%d%n",
            committed, response.statusCode());
        if (committed) {
            assertEquals(200, response.statusCode());
            assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("text/event-stream"));
            assertTrue(response.body().lines().allMatch(line -> line.isBlank() || line.startsWith(":")),
                "Expected EOF with at most the opening SSE comment");
        } else {
            assertStreamError(response, 503, "NOTIFICATION_STREAM_UNAVAILABLE");
        }
        assertEquals(0, database.unreadCount(reader));
    }

    @Test
    @DisplayName("미커밋 헤더 flush 직전에 큐가 포화되면 JSON 503을 반환하고 세 연결을 다시 받는다")
    void rejectsOverflowWhileHeaderFlushIsStillUncommitted() throws Exception {
        var barrier = server.getBean(SseTestWriteFailure.class).pauseHeaderFlush();
        var pending = streamWithOutputBarrier(barrier);
        try {
            assertTrue(barrier.entered().await(5, TimeUnit.SECONDS));
            assertEquals(Boolean.FALSE, barrier.committed().get(), "Expected an uncommitted servlet response");
            commitReadsToFillQueue();
        } finally {
            barrier.release().countDown();
        }
        assertStreamError(pending.get(6, TimeUnit.SECONDS), 503, "NOTIFICATION_STREAM_UNAVAILABLE");
        assertEquals(0, database.unreadCount(reader));
        Instant expiry = Instant.now().plusSeconds(6);
        try (var first = SseTestStream.open(httpOrigin, reader, expiry, null);
             var second = SseTestStream.open(httpOrigin, reader, expiry, null);
             var third = SseTestStream.open(httpOrigin, other, expiry, null)) {
            first.assertEnd(8);
            second.assertEnd(2);
            third.assertEnd(2);
        }
    }

    private CompletableFuture<HttpResponse<String>> streamWithOutputBarrier(SseTestWriteFailure.Barrier barrier) {
        return CLIENT.sendAsync(request("GET", SseTestStream.PATH)
            .headers("Accept", "text/event-stream", SseTestWriteFailure.HEADER, barrier.key(),
                ACCOUNT_ID_HEADER, reader, INTERNAL_TOKEN_HEADER, GatewayTestToken.forAccount(reader))
            .build(), HttpResponse.BodyHandlers.ofString());
    }

    private void commitReadsToFillQueue() throws Exception {
        for (int row = 0; row < 33; row++) {
            String id = database.insert(reader, null, CREATED_AT);
            send("PATCH", readPath(id), reader).success();
        }
    }

    private CompletableFuture<HttpResponse<String>> delayedStream(SseTestDispatchBarrier.Gate gate, Instant expiry) {
        return CLIENT.sendAsync(request("GET", SseTestStream.PATH)
            .headers("Accept", "text/event-stream", SseTestDispatchBarrier.HEADER, gate.key(),
                ACCOUNT_ID_HEADER, reader, INTERNAL_TOKEN_HEADER, GatewayTestToken.forAccountUntil(reader, expiry))
            .build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void assertStreamError(HttpResponse<String> response, int status, String code) {
        assertEquals(status, response.statusCode());
        assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("application/json"));
        new Reply(status, JSON.readTree(response.body()), response.headers().firstValue("WWW-Authenticate").orElse(null))
            .assertError(status, code);
    }

    private static CompletableFuture<Reply> sendAsync(String method, String path, String subject) {
        HttpRequest.Builder request = request(method, path);
        if (subject != null) {
            request.headers(ACCOUNT_ID_HEADER, subject, INTERNAL_TOKEN_HEADER, GatewayTestToken.forAccount(subject));
        }
        return sendAsync(request);
    }

    private static HttpRequest.Builder request(String method, String path) {
        return HttpRequest.newBuilder(URI.create(httpOrigin + path))
            .timeout(Duration.ofSeconds(20))
            .method(method, HttpRequest.BodyPublishers.noBody());
    }

    private static CompletableFuture<Reply> sendAsync(HttpRequest.Builder request) {
        return CLIENT.sendAsync(request.build(), HttpResponse.BodyHandlers.ofString())
            .thenApply(response -> new Reply(
                response.statusCode(),
                JSON.readTree(response.body()),
                response.headers().firstValue("WWW-Authenticate").orElse(null)
            ));
    }

    private static Reply send(String method, String path, String subject) {
        return sendAsync(method, path, subject).join();
    }

    private static int unreadCount(String subject) {
        JsonNode result = send("GET", COUNT, subject).success();
        assertFields(result, "unreadCount");
        return result.path("unreadCount").asInt();
    }

    private static String readPath(String id) {
        return INBOX + "/" + id + "/read";
    }

    private static OffsetDateTime parseOffset(JsonNode node, String field) {
        return OffsetDateTime.parse(node.path(field).asString());
    }

    private static void assertFields(JsonNode node, String... fields) {
        assertTrue(node.isObject(), node::toString);
        assertEquals(fields.length, node.size(), node::toString);
        for (String field : fields) {
            assertTrue(node.has(field), () -> "Missing field: " + field);
        }
    }

    private record Reply(int status, JsonNode body, String authenticationChallenge) {

        JsonNode success() {
            assertEquals(200, status, body::toString);
            assertFields(body, "data");
            return body.path("data");
        }

        void assertError(int code, String error) {
            assertEquals(code, status, body::toString);
            assertFields(body, "code", "message");
            assertEquals(error, body.path("code").asString());
            assertFalse(body.path("message").asString().isBlank());
            if (code == 401) {
                assertEquals("Bearer", authenticationChallenge);
            }
        }
    }
}
