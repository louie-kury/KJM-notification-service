package com.louiekury.notification.adapter.out.mysql;

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

import org.flywaydb.core.api.MigrationVersion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration(proxyBeanMethods = false)
class NotificationSchemaConfiguration {

    private static final Logger log = LoggerFactory.getLogger(NotificationSchemaConfiguration.class);
    private static final MigrationVersion V1 = MigrationVersion.fromVersion("1");
    private static final Pattern TYPE_CHECK = Pattern.compile(
            "\\(\\s*(?:`type`|type)\\s+IN\\s*\\(([^()]*)\\)\\s*\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern TYPE_LITERAL = Pattern.compile("(?:_[a-zA-Z0-9]+)?'([A-Z_]+)'");
    private static final Set<String> TEAM_TYPES = Set.of("COMMENT", "REPLY", "FOLLOW", "RESERVATION", "CONSULTATION");

    @Bean
    FlywayMigrationStrategy notificationSchemaMigration() {
        return flyway -> {
            var configuration = flyway.getConfiguration();
            var jdbc = new JdbcTemplate(configuration.getDataSource());
            if ("svc_notification".equals(jdbc.queryForObject("SELECT DATABASE()", String.class))) {
                var tables = jdbc.queryForList("""
                        SELECT table_name FROM information_schema.tables
                        WHERE table_schema = DATABASE()
                        """, String.class);
                if (!tables.isEmpty() && !tables.contains(configuration.getTable())) {
                    if (!tables.containsAll(Set.of("notification", "outbox"))) {
                        throw new IllegalStateException("기존 svc_notification에서 팀 알림 테이블을 확인할 수 없습니다.");
                    }
                    var migrations = flyway.info().all();
                    if (migrations.length != 1 || !V1.equals(migrations[0].getVersion())) {
                        throw new IllegalStateException("팀 svc_notification에 후속 마이그레이션을 적용하려면 Flyway 이력이 필요합니다.");
                    }
                    verifyTeamNotificationTable(jdbc);
                    log.info("Verified the externally managed svc_notification schema");
                    return;
                }
            }
            flyway.migrate();
        };
    }

    private static void verifyTeamNotificationTable(JdbcTemplate jdbc) {
        var columns = jdbc.queryForList("""
                SELECT CONCAT(column_name, ' ', column_type,
                              IF(is_nullable = 'YES', ' NULL', ''),
                              IF(extra = '', '', CONCAT(' ', extra)))
                FROM information_schema.columns
                JOIN information_schema.tables USING (table_schema, table_name)
                WHERE table_schema = DATABASE() AND table_name = 'notification'
                  AND table_type = 'BASE TABLE' AND engine = 'InnoDB'
                """, String.class);
        var requiredColumns = Set.of("id bigint auto_increment", "uuid char(36)",
                "recipient_uuid char(36)", "actor_uuid char(36)", "event_id char(36)", "type varchar(30)",
                "title varchar(200)", "content varchar(500)", "target_type varchar(30)",
                "target_uuid char(36)", "read_at datetime NULL", "created_at datetime");
        if (!new HashSet<>(columns).equals(requiredColumns)) {
            throw new IllegalStateException("팀 notification 테이블의 엔진 또는 컬럼 정의가 서비스 계약과 일치하지 않습니다.");
        }

        var indexes = jdbc.queryForList("""
                SELECT CONCAT(IF(index_name = 'PRIMARY', 'PRIMARY', 'UNIQUE'), ' ',
                              GROUP_CONCAT(CASE WHEN sub_part IS NULL AND expression IS NULL THEN column_name
                                                ELSE '<prefix-or-expression>' END ORDER BY seq_in_index))
                FROM information_schema.statistics
                WHERE table_schema = DATABASE() AND table_name = 'notification' AND non_unique = 0
                GROUP BY index_name
                """, String.class);
        if (!new HashSet<>(indexes).equals(Set.of("PRIMARY id", "UNIQUE uuid", "UNIQUE recipient_uuid,event_id"))) {
            throw new IllegalStateException("팀 notification의 기본키 또는 유일 키가 서비스 계약과 일치하지 않습니다.");
        }

        var checks = jdbc.queryForList("""
                SELECT cc.check_clause
                FROM information_schema.table_constraints tc
                JOIN information_schema.check_constraints cc
                  ON cc.constraint_schema = tc.constraint_schema AND cc.constraint_name = tc.constraint_name
                WHERE tc.table_schema = DATABASE() AND tc.table_name = 'notification'
                  AND tc.constraint_type = 'CHECK' AND tc.enforced = 'YES'
                """, String.class);
        if (checks.size() != 1 || !isTeamTypeCheck(checks.get(0))) {
            throw new IllegalStateException("팀 notification의 알림 유형 제약이 서비스 계약과 일치하지 않습니다.");
        }
    }

    private static boolean isTeamTypeCheck(String clause) {
        // MySQL metadata may escape literal quotes and prefix them with the DDL connection's character set.
        var predicate = TYPE_CHECK.matcher(clause.replace("\\'", "'").strip());
        if (!predicate.matches()) {
            return false;
        }
        var types = new HashSet<String>();
        for (String token : predicate.group(1).split(",", -1)) {
            var literal = TYPE_LITERAL.matcher(token.strip());
            if (!literal.matches()) {
                return false;
            }
            types.add(literal.group(1));
        }
        return types.equals(TEAM_TYPES);
    }
}
