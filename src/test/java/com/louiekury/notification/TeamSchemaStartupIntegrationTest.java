package com.louiekury.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.env.MapPropertySource;

@EnabledIfEnvironmentVariable(named = "NOTIFICATION_TEST_TEAM_SCHEMA_URL", matches = ".+")
class TeamSchemaStartupIntegrationTest {

    // Use a disposable MySQL initialized with the team's notification/outbox DDL and a SELECT-only user.
    @Test
    void requiresHistoryForV2AndAllowsReadOnlyTeamSchemaWithV1(@TempDir Path migrations) throws Exception {
        String url = System.getenv("NOTIFICATION_TEST_TEAM_SCHEMA_URL");
        assertTrue(url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/svc_notification(?:\\?.*)?"));
        String user = System.getenv("NOTIFICATION_TEST_DB_USER");
        String password = System.getenv("NOTIFICATION_TEST_DB_PASSWORD");

        try (var connection = DriverManager.getConnection(url, user, password);
             var statement = connection.createStatement()) {
            var tables = new HashSet<String>();
            try (var rows = statement.executeQuery("SHOW TABLES")) {
                while (rows.next()) {
                    tables.add(rows.getString(1));
                }
            }
            assertEquals(Set.of("notification", "outbox"), tables);

            Map<String, Object> settings = Map.of(
                "server.address", "127.0.0.1", "server.port", "0", "eureka.client.enabled", false,
                "spring.datasource.url", url, "spring.datasource.username", user,
                "spring.datasource.password", password);
            var failure = assertThrows(BeanCreationException.class, () -> application(settings).run().close());
            assertEquals("팀 svc_notification에 후속 마이그레이션을 적용하려면 Flyway 이력이 필요합니다.",
                NestedExceptionUtils.getMostSpecificCause(failure).getMessage());

            String v1Name = "V1__create_notification.sql";
            try (var migration = getClass().getResourceAsStream("/db/migration/" + v1Name)) {
                Files.copy(migration, migrations.resolve(v1Name));
            }
            var v1Settings = new HashMap<>(settings);
            v1Settings.put("spring.flyway.locations", "filesystem:" + migrations.toString().replace('\\', '/'));
            try (var server = application(v1Settings).run()) {
                assertTrue(server.isActive());
            }
            try (var rows = statement.executeQuery("SHOW TABLES LIKE 'flyway_schema_history'")) {
                assertFalse(rows.next());
            }
        }
    }

    private SpringApplicationBuilder application(Map<String, Object> settings) {
        return new SpringApplicationBuilder(NotificationApplication.class)
            .initializers(context -> context.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("teamSchemaTest", settings)));
    }
}
