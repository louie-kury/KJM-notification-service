package com.louiekury.notification.adapter.out.mysql;

import java.util.HashSet;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration(proxyBeanMethods = false)
class NotificationSchemaConfiguration {

    static final String VERIFICATION_BEAN = "notificationSchemaVerification";

    private static final Logger log = LoggerFactory.getLogger(NotificationSchemaConfiguration.class);
    private static final Set<String> NOTIFICATION_COLUMNS = Set.of(
            "id bigint auto_increment", "uuid char(36)", "recipient_uuid char(36)", "actor_uuid char(36)",
            "event_id char(36)", "type varchar(30)", "title varchar(200)", "content varchar(500)",
            "target_type varchar(30)", "target_uuid char(36)", "read_at datetime NULL", "created_at datetime");
    private static final Set<String> RECEIPT_COLUMNS = Set.of("recipient_uuid char(36)", "event_id char(36)");
    private static final Set<String> NOTIFICATION_INDEXES = Set.of("PRIMARY id", "UNIQUE uuid",
            "UNIQUE recipient_uuid,event_id", "idx_notification_retention read_at,id");
    private static final Set<String> RECEIPT_INDEXES = Set.of("PRIMARY recipient_uuid,event_id");

    @Bean(VERIFICATION_BEAN)
    InitializingBean notificationSchemaVerification(JdbcTemplate jdbc) {
        return () -> {
            verifyTable(jdbc, "notification", NOTIFICATION_COLUMNS, NOTIFICATION_INDEXES);
            verifyTable(jdbc, "notification_event_receipt", RECEIPT_COLUMNS, RECEIPT_INDEXES);
            verifyEventReceipts(jdbc);
            log.info("Verified the externally managed notification schema");
        };
    }

    private static void verifyTable(JdbcTemplate jdbc, String table, Set<String> requiredColumns,
                                    Set<String> requiredIndexes) {
        var columns = jdbc.queryForList("""
                SELECT CONCAT(column_name, ' ', column_type,
                              IF(is_nullable = 'YES' AND column_name NOT IN ('target_type', 'target_uuid'),
                                 ' NULL', ''),
                              IF(extra = '', '', CONCAT(' ', extra)))
                FROM information_schema.columns
                JOIN information_schema.tables USING (table_schema, table_name)
                WHERE table_schema = DATABASE() AND table_name = ?
                  AND table_type = 'BASE TABLE' AND engine = 'InnoDB'
                """, String.class, table);
        if (!new HashSet<>(columns).equals(requiredColumns)) {
            throw new IllegalStateException("공용 DB 스키마의 " + table + " 테이블 또는 컬럼 정의를 확인해 주세요.");
        }

        var indexes = jdbc.queryForList("""
                SELECT CONCAT(CASE WHEN index_name = 'PRIMARY' THEN 'PRIMARY'
                                   WHEN non_unique = 0 THEN 'UNIQUE' ELSE index_name END, ' ',
                              GROUP_CONCAT(CASE WHEN sub_part IS NULL AND expression IS NULL THEN column_name
                                                ELSE '<prefix-or-expression>' END ORDER BY seq_in_index))
                FROM information_schema.statistics
                WHERE table_schema = DATABASE() AND table_name = ?
                  AND (non_unique = 0 OR index_name = 'idx_notification_retention')
                  AND is_visible = 'YES' AND index_type = 'BTREE'
                GROUP BY index_name, non_unique
                """, String.class, table);
        if (!new HashSet<>(indexes).equals(requiredIndexes)) {
            throw new IllegalStateException("공용 DB 스키마의 " + table + " 기본키, 유일 키 또는 정리 인덱스를 확인해 주세요.");
        }
    }

    private static void verifyEventReceipts(JdbcTemplate jdbc) {
        boolean missingReceipt = Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM notification AS n
                    WHERE NOT EXISTS (
                        SELECT 1 FROM notification_event_receipt AS r
                        WHERE r.recipient_uuid = n.recipient_uuid AND r.event_id = n.event_id
                    )
                )
                """, Boolean.class));
        if (missingReceipt) {
            throw new IllegalStateException("공용 DB 스키마의 기존 알림 중 중복 방지 키가 없는 행이 있습니다.");
        }
    }
}
