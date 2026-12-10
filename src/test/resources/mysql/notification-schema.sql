CREATE TABLE notification (
    id BIGINT NOT NULL AUTO_INCREMENT,
    uuid CHAR(36) NOT NULL,
    recipient_uuid CHAR(36) NOT NULL,
    actor_uuid CHAR(36) NOT NULL,
    event_id CHAR(36) NOT NULL,
    type VARCHAR(30) NOT NULL,
    title VARCHAR(200) NOT NULL,
    content VARCHAR(500) NOT NULL,
    target_type VARCHAR(30) NULL,
    target_uuid CHAR(36) NULL,
    read_at DATETIME NULL DEFAULT NULL,
    created_at DATETIME NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_notification_uuid (uuid),
    UNIQUE KEY uk_notification_event (recipient_uuid, event_id),
    KEY idx_notification_inbox (recipient_uuid, read_at, created_at),
    CONSTRAINT chk_notification_target_pair CHECK (
        (target_type IS NULL AND target_uuid IS NULL)
        OR (target_type IS NOT NULL AND target_uuid IS NOT NULL)
    )
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4;

CREATE TABLE IF NOT EXISTS outbox (
    id BIGINT NOT NULL AUTO_INCREMENT,
    event_id CHAR(36) NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    aggregate_uuid CHAR(36) NOT NULL,
    payload JSON NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    published_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_outbox_event (event_id),
    KEY idx_outbox_unpublished (published_at, id)
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4;
