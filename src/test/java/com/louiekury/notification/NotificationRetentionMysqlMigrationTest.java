package com.louiekury.notification;

import java.io.IOException;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.env.MapPropertySource;

import static com.louiekury.notification.InboxMysqlFixture.CREATED_AT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfEnvironmentVariable(named = "NOTIFICATION_TEST_JDBC_URL", matches = ".+")
@EnabledIfEnvironmentVariable(named = "NOTIFICATION_TEST_MIGRATION_JDBC_URL", matches = ".+")
class NotificationRetentionMysqlMigrationTest {

    @Test
    @DisplayName("보관 SQL을 적용하면 기존 알림과 수신자별 이벤트 키를 보존한다")
    void appliesRetentionSqlAndBackfillsEventReceipts() throws IOException, SQLException {
        var database = migrationDatabase();
        assertEmptyDatabase(database);

        try {
            database.applySql("notification-schema.sql");
            String eventId = UUID.randomUUID().toString();
            String reader = UUID.randomUUID().toString();
            String other = UUID.randomUUID().toString();
            LocalDateTime readAt = CREATED_AT.plusMinutes(5);
            String read = seedNotification(database, reader, eventId);
            String unread = seedNotification(database, other, eventId);
            database.setReadAt(read, readAt);

            database.applySql("notification-retention.sql");

            assertEquals(Set.of(reader, other), receiptRecipients(database, eventId));
            assertEquals(readAt, database.readAt(read));
            assertNull(database.readAt(unread));
        } finally {
            dropSchema(database);
        }
    }

    @Test
    @DisplayName("정리 테이블과 인덱스가 있어도 기존 알림의 중복 방지 키가 없으면 기동을 중단한다")
    void rejectsStartupWhenAnExistingNotificationHasNoReceipt() throws IOException, SQLException {
        var database = migrationDatabase();
        assertEmptyDatabase(database);

        try {
            database.prepareSchema();
            String eventId = UUID.randomUUID().toString();
            String notificationId = seedNotification(database, UUID.randomUUID().toString(), eventId);
            LocalDateTime readAt = CREATED_AT.plusMinutes(5);
            database.setReadAt(notificationId, readAt);
            assertTrue(receiptRecipients(database, eventId).isEmpty());

            Map<String, Object> settings = Map.of("eureka.client.enabled", false, "notification.kafka.enabled", false,
                "spring.datasource.url", database.url(), "spring.datasource.username", database.user(),
                "spring.datasource.password", database.password());
            var app = new SpringApplicationBuilder(NotificationApplication.class)
                .web(WebApplicationType.NONE)
                .initializers(context -> context.getEnvironment().getPropertySources()
                    .addFirst(new MapPropertySource("retentionStartupTest", settings)));

            var failure = assertThrows(BeanCreationException.class, () -> app.run().close());
            var cause = assertInstanceOf(IllegalStateException.class, NestedExceptionUtils.getMostSpecificCause(failure));
            assertEquals("공용 DB 스키마의 기존 알림 중 중복 방지 키가 없는 행이 있습니다.", cause.getMessage());
            assertEquals(readAt, database.readAt(notificationId));
            assertTrue(receiptRecipients(database, eventId).isEmpty());
        } finally {
            dropSchema(database);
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

    private static void dropSchema(InboxMysqlFixture database) throws SQLException {
        try (var connection = database.connect(); var statement = connection.createStatement()) {
            statement.executeUpdate("DROP TABLE IF EXISTS notification_event_receipt, outbox, notification");
        }
    }

    private static String seedNotification(InboxMysqlFixture database, String recipient, String eventId)
        throws SQLException {
        try (var connection = database.connect()) {
            return database.insertNotification(connection, recipient, null, CREATED_AT, eventId);
        }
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
