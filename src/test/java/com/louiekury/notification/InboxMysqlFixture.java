package com.louiekury.notification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

record InboxMysqlFixture(String url, String user, String password) {

    static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 12, 3, 1, 0);

    InboxMysqlFixture {
        if (url == null || !url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/notification_test_[a-zA-Z0-9_]+(?:\\?.*)?")) {
            throw new IllegalArgumentException("Use a dedicated loopback MySQL notification_test_* database");
        }
    }

    static InboxMysqlFixture fromEnvironment() {
        return new InboxMysqlFixture(
            System.getenv("NOTIFICATION_TEST_JDBC_URL"),
            requiredEnvironment("NOTIFICATION_TEST_DB_USER"),
            requiredEnvironment("NOTIFICATION_TEST_DB_PASSWORD")
        );
    }

    Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    void prepareSchema() throws IOException, SQLException {
        try (var connection = connect()) {
            if (!hasTable(connection, "notification")) {
                applySql("notification-schema.sql");
            }
            if (!hasTable(connection, "notification_event_receipt")) {
                applySql("notification-retention.sql");
            }
        }
    }

    void applySql(String filename) throws IOException, SQLException {
        String sql;
        try (var stream = InboxMysqlFixture.class.getResourceAsStream("/mysql/" + filename)) {
            if (stream == null) {
                throw new IllegalArgumentException("Missing test schema SQL: " + filename);
            }
            sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        try (var connection = connect(); var statement = connection.createStatement()) {
            for (String command : sql.split(";")) {
                if (!command.isBlank()) {
                    statement.executeUpdate(command);
                }
            }
        }
    }

    private static boolean hasTable(Connection connection, String table) throws SQLException {
        try (var query = connection.prepareStatement("""
            SELECT 1 FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = ?
            """)) {
            query.setString(1, table);
            try (var rows = query.executeQuery()) {
                return rows.next();
            }
        }
    }

    String insert(String recipient, String target, LocalDateTime createdAt) throws SQLException {
        try (Connection connection = connect()) {
            return insert(connection, recipient, target, createdAt);
        }
    }

    String insert(Connection connection, String recipient, String target, LocalDateTime createdAt) throws SQLException {
        String eventId = UUID.randomUUID().toString();
        String id = insertNotification(connection, recipient, target, createdAt, eventId);
        try (var statement = connection.prepareStatement(
            "INSERT INTO notification_event_receipt (recipient_uuid, event_id) VALUES (?, ?)")) {
            statement.setString(1, recipient);
            statement.setString(2, eventId);
            statement.executeUpdate();
        }
        return id;
    }

    String insertNotification(Connection connection, String recipient, String target, LocalDateTime createdAt,
                              String eventId) throws SQLException {
        String id = UUID.randomUUID().toString();
        String sql = """
            INSERT INTO notification
                (uuid, recipient_uuid, actor_uuid, event_id, type, title, content, target_type, target_uuid, created_at)
            VALUES (?, ?, ?, ?, 'FOLLOW', 'test title', 'test content', ?, ?, ?)
            """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, id);
            statement.setString(2, recipient);
            statement.setString(3, UUID.randomUUID().toString());
            statement.setString(4, eventId);
            if (target == null) {
                statement.setNull(5, Types.VARCHAR);
                statement.setNull(6, Types.CHAR);
            } else {
                statement.setString(5, "PROFILE");
                statement.setString(6, target);
            }
            statement.setObject(7, createdAt);
            statement.executeUpdate();
        }
        return id;
    }

    int unreadCount(String recipient) throws SQLException {
        try (var connection = connect(); var query = connection.prepareStatement(
            "SELECT COUNT(*) FROM notification WHERE recipient_uuid = ? AND read_at IS NULL")) {
            query.setString(1, recipient);
            try (var result = query.executeQuery()) {
                assertTrue(result.next());
                return result.getInt(1);
            }
        }
    }

    long lock(Connection connection, String id) throws SQLException {
        return rowId(connection, id, true);
    }

    long rowId(Connection connection, String id) throws SQLException {
        return rowId(connection, id, false);
    }

    private long rowId(Connection connection, String id, boolean lock) throws SQLException {
        String sql = "SELECT id FROM notification WHERE uuid = ?" + (lock ? " FOR UPDATE" : "");
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, id);
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                return result.getLong("id");
            }
        }
    }

    LocalDateTime readAt(String id) throws SQLException {
        try (Connection connection = connect()) {
            return readAt(connection, id);
        }
    }

    void setReadAt(String id, LocalDateTime readAt) throws SQLException {
        try (var connection = connect();
             var statement = connection.prepareStatement("UPDATE notification SET read_at = ? WHERE uuid = ?")) {
            statement.setObject(1, readAt);
            statement.setString(2, id);
            assertEquals(1, statement.executeUpdate());
        }
    }

    LocalDateTime readAt(Connection connection, String id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
            "SELECT read_at FROM notification WHERE uuid = ?")) {
            statement.setString(1, id);
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                return result.getObject("read_at", LocalDateTime.class);
            }
        }
    }

    void awaitRowLockRequests(int count) throws SQLException, InterruptedException {
        awaitRowLockRequests("notification", count);
    }

    void awaitRowLockRequests(String table, int count) throws SQLException, InterruptedException {
        String sql = """
            SELECT COUNT(DISTINCT waiting.REQUESTING_THREAD_ID)
            FROM performance_schema.data_lock_waits waiting
            JOIN performance_schema.data_locks locks
              ON locks.ENGINE_LOCK_ID = waiting.REQUESTING_ENGINE_LOCK_ID
            WHERE locks.OBJECT_SCHEMA = DATABASE() AND locks.OBJECT_NAME = ?
            """;
        Instant deadline = Instant.now().plus(Duration.ofSeconds(5));
        try (Connection connection = connect(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, table);
            while (Instant.now().isBefore(deadline)) {
                try (ResultSet result = statement.executeQuery()) {
                    if (result.next() && result.getInt(1) >= count) {
                        return;
                    }
                }
                Thread.sleep(25);
            }
        }
        fail("The expected MySQL row lock waits were not observed: " + count);
    }

    void deleteRecipientFixtures(String reader, String other) throws SQLException {
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(
                 "DELETE FROM notification WHERE recipient_uuid IN (?, ?)")) {
            statement.setString(1, reader);
            statement.setString(2, other);
            statement.executeUpdate();
        }
    }

    private static String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing integration test environment variable: " + name);
        }
        return value;
    }
}
