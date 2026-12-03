package com.louiekury.notification;

import com.louiekury.notification.adapter.in.web.security.GatewayTestToken;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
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
import org.springframework.core.env.MapPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static com.louiekury.notification.InboxMysqlFixture.CREATED_AT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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

    private static ConfigurableApplicationContext server;
    private static InboxMysqlFixture database;
    private static String httpOrigin;

    private final String reader = UUID.randomUUID().toString();
    private final String other = UUID.randomUUID().toString();

    @BeforeAll
    static void startServer() {
        database = InboxMysqlFixture.fromEnvironment();
        Map<String, Object> settings = Map.of(
            "server.address", "127.0.0.1",
            "server.port", "0",
            "spring.datasource.url", database.url(),
            "spring.datasource.username", database.user(),
            "spring.datasource.password", database.password(),
            "spring.datasource.hikari.connection-init-sql", "SET SESSION innodb_lock_wait_timeout = 8",
            "eureka.client.enabled", false,
            "notification.gateway.internal-token-secret", GatewayTestToken.ENCODED_SECRET
        );
        server = new SpringApplicationBuilder(
            NotificationApplication.class, InboxMysqlWriteBarrier.class)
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
