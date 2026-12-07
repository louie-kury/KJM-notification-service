CREATE TABLE notification_event_receipt (
    recipient_uuid CHAR(36) NOT NULL,
    event_id CHAR(36) NOT NULL,
    PRIMARY KEY (recipient_uuid, event_id)
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4;

INSERT INTO notification_event_receipt (recipient_uuid, event_id)
SELECT recipient_uuid, event_id FROM notification;

ALTER TABLE notification ADD INDEX idx_notification_retention (read_at, id);
