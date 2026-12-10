package com.louiekury.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.env.MapPropertySource;

class TeamSchemaStartupIntegrationTest {

    @Test
    @EnabledIfEnvironmentVariable(named = "NOTIFICATION_TEST_TEAM_SCHEMA_URL", matches = ".+")
    void startsWithExternallyPreparedTeamSchemaAndReadOnlyAccount() throws SQLException {
        Map<String, Object> settings = settings("NOTIFICATION_TEST_TEAM_SCHEMA_URL");
        try (var connection = connect(settings)) {
            Set<String> before = tables(connection);
            assertTrue(before.containsAll(Set.of("notification", "outbox", "notification_event_receipt")));
            try (var server = application(settings).run()) {
                assertTrue(server.isActive());
            }
            assertEquals(before, tables(connection));
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "NOTIFICATION_TEST_TEAM_SCHEMA_INCOMPLETE_URL", matches = ".+")
    void rejectsTeamSchemaWithoutRetentionTablesAndDoesNotCreateThem() throws SQLException {
        Map<String, Object> settings = settings("NOTIFICATION_TEST_TEAM_SCHEMA_INCOMPLETE_URL");
        try (var connection = connect(settings)) {
            Set<String> before = tables(connection);
            assertTrue(before.containsAll(Set.of("notification", "outbox")));
            assertFalse(before.contains("notification_event_receipt"));

            var failure = assertThrows(BeanCreationException.class, () -> application(settings).run().close());
            assertTrue(NestedExceptionUtils.getMostSpecificCause(failure).getMessage().contains("공용 DB 스키마"));
            assertEquals(before, tables(connection));
        }
    }

    private Map<String, Object> settings(String urlVariable) {
        String url = System.getenv(urlVariable);
        assertTrue(url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/svc_notification(?:\\?.*)?"));
        return Map.of("server.address", "127.0.0.1", "server.port", "0", "eureka.client.enabled", false,
            "spring.datasource.url", url, "spring.datasource.username", System.getenv("NOTIFICATION_TEST_DB_USER"),
            "spring.datasource.password", System.getenv("NOTIFICATION_TEST_DB_PASSWORD"));
    }

    private Connection connect(Map<String, Object> settings) throws SQLException {
        return DriverManager.getConnection((String) settings.get("spring.datasource.url"),
            (String) settings.get("spring.datasource.username"), (String) settings.get("spring.datasource.password"));
    }

    private Set<String> tables(Connection connection) throws SQLException {
        try (var statement = connection.createStatement(); var rows = statement.executeQuery("SHOW TABLES")) {
            Set<String> tables = new HashSet<>();
            while (rows.next()) {
                tables.add(rows.getString(1));
            }
            return tables;
        }
    }

    private SpringApplicationBuilder application(Map<String, Object> settings) {
        return new SpringApplicationBuilder(NotificationApplication.class)
            .initializers(context -> context.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("teamSchemaTest", settings)));
    }
}
