package com.louiekury.notification.adapter.in.kafka;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import com.louiekury.notification.application.port.in.command.CreateCommentNotificationUseCase;

import tools.jackson.databind.json.JsonMapper;

@Component
@ConditionalOnProperty(prefix = "notification.kafka", name = "enabled", havingValue = "true")
class CommentCreatedKafkaListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(CommentCreatedKafkaListener.class);

    private final CommentCreatedEventReader eventReader;
    private final CreateCommentNotificationUseCase createNotification;

    CommentCreatedKafkaListener(JsonMapper mapper, CreateCommentNotificationUseCase createNotification) {
        this.eventReader = new CommentCreatedEventReader(mapper);
        this.createNotification = createNotification;
    }

    @KafkaListener(topics = "${notification.kafka.comment-topic}", groupId = "${notification.kafka.comment-group-id}")
    void consume(ConsumerRecord<byte[], byte[]> record, Acknowledgment acknowledgment) {
        CommentCreatedEvent event = eventReader.read(record.key(), record.value());
        var result = createNotification.create(
                event.eventId(), event.postUuid(), event.commentAuthorUuid(), event.recipientUuid(), event.reply());
        KafkaOffset.commit(acknowledgment);
        LOGGER.info("Comment event handled: result={} topic={} partition={} offset={}",
                result, record.topic(), record.partition(), record.offset());
    }
}
