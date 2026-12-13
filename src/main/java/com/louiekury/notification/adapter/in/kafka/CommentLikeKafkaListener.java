package com.louiekury.notification.adapter.in.kafka;

import com.louiekury.notification.application.port.in.command.CreateLikeNotificationUseCase;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "notification.kafka", name = {"enabled", "comment-like-enabled"}, havingValue = "true")
class CommentLikeKafkaListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(CommentLikeKafkaListener.class);

    private final LikeEventReader eventReader;
    private final CreateLikeNotificationUseCase createNotification;

    CommentLikeKafkaListener(LikeEventReader eventReader, CreateLikeNotificationUseCase createNotification) {
        this.eventReader = eventReader;
        this.createNotification = createNotification;
    }

    @KafkaListener(
        topics = "${notification.kafka.comment-like-topic}",
        groupId = "${notification.kafka.comment-like-group-id}"
    )
    void consume(ConsumerRecord<byte[], byte[]> record, Acknowledgment acknowledgment) {
        String result = eventReader.readCommentLike(record.key(), record.value())
            .map(createNotification::create)
            .map(Enum::name)
            .orElse("IGNORED");
        KafkaOffset.commit(acknowledgment);
        LOGGER.info("Comment like event handled: result={} topic={} partition={} offset={}",
            result, record.topic(), record.partition(), record.offset());
    }
}
