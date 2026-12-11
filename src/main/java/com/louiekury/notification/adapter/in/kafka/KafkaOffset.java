package com.louiekury.notification.adapter.in.kafka;

import org.springframework.kafka.support.Acknowledgment;

final class KafkaOffset {

    private KafkaOffset() {
    }

    static void commit(Acknowledgment acknowledgment) {
        try {
            acknowledgment.acknowledge();
        } catch (RuntimeException exception) {
            throw new OffsetCommitFailedException(exception);
        }
    }

    static final class OffsetCommitFailedException extends RuntimeException {

        private OffsetCommitFailedException(RuntimeException cause) {
            super("Kafka offset commit failed after event processing", cause);
        }
    }
}
