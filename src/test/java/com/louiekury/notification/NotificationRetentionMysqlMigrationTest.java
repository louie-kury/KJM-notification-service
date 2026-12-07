package com.louiekury.notification;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static com.louiekury.notification.InboxMysqlFixture.CREATED_AT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfEnvironmentVariable(named = "NOTIFICATION_TEST_JDBC_URL", matches = ".+")
@EnabledIfEnvironmentVariable(named = "NOTIFICATION_TEST_MIGRATION_JDBC_URL", matches = ".+")
class NotificationRetentionMysqlMigrationTest {

    @Test
    @DisplayName("빈 DB에 V1을 적용한 후 V2로 승격하면 기존 알림과 수신자별 이벤트 키를 보존한다")
    void upgradesV1NotificationsAndBackfillsEventReceipts() throws SQLException {
        var database = migrationDatabase();
        assertEmptyDatabase(database);
        var version1 = Flyway.configure().dataSource(database.url(), database.user(), database.password())
            .target("1").load();
        var latest = Flyway.configure().dataSource(database.url(), database.user(), database.password())
            .cleanDisabled(false).load();

        try {
            assertEquals(1, version1.migrate().migrationsExecuted);
            String eventId = UUID.randomUUID().toString();
            String reader = UUID.randomUUID().toString();
            String other = UUID.randomUUID().toString();
            LocalDateTime readAt = CREATED_AT.plusMinutes(5);
            String read = seedNotification(database, reader, eventId);
            String unread = seedNotification(database, other, eventId);
            database.setReadAt(read, readAt);

            latest.migrate();

            assertEquals(Set.of(reader, other), receiptRecipients(database, eventId));
            assertEquals(readAt, database.readAt(read));
            assertNull(database.readAt(unread));
        } finally {
            latest.clean();
        }
    }

    private static InboxMysqlFixture migrationDatabase() {
        var applicationDatabase = InboxMysqlFixture.fromEnvironment();
        String url = System.getenv("NOTIFICATION_TEST_MIGRATION_JDBC_URL");
        String databaseName = url.split("\\?", 2)[0];
        if (!databaseName.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/notification_test_retention_upgrade")
            || applicationDatabase.url().split("\\?", 2)[0].endsWith("/notification_test_retention_upgrade")) {
            throw new IllegalArgumentException("Use a separate loopback notification_test_retention_upgrade database");
        }
        return new InboxMysqlFixture(url, applicationDatabase.user(), applicationDatabase.password());
    }

    private static void assertEmptyDatabase(InboxMysqlFixture database) throws SQLException {
        try (var connection = database.connect(); var query = connection.prepareStatement("""
            SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE()
            """); var rows = query.executeQuery()) {
            assertTrue(rows.next());
            assertEquals(0, rows.getInt(1), "Expected an empty dedicated migration database");
        }
    }

    private static String seedNotification(InboxMysqlFixture database, String recipient, String eventId)
        throws SQLException {
        String id = database.insert(recipient, null, CREATED_AT);
        try (var connection = database.connect();
             var statement = connection.prepareStatement("UPDATE notification SET event_id = ? WHERE uuid = ?")) {
            statement.setString(1, eventId);
            statement.setString(2, id);
            assertEquals(1, statement.executeUpdate());
        }
        return id;
    }

    private static Set<String> receiptRecipients(InboxMysqlFixture database, String eventId) throws SQLException {
        try (var connection = database.connect(); var query = connection.prepareStatement("""
            SELECT recipient_uuid FROM notification_event_receipt WHERE event_id = ?
            """)) {
            query.setString(1, eventId);
            try (var rows = query.executeQuery()) {
                Set<String> recipients = new HashSet<>();
                while (rows.next()) {
                    assertTrue(recipients.add(rows.getString("recipient_uuid")));
                }
                return recipients;
            }
        }
    }
}
