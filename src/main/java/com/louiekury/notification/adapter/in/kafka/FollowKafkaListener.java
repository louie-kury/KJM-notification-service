package com.louiekury.notification.adapter.in.kafka;

import com.louiekury.notification.application.port.in.command.CreateFollowNotificationUseCase;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
@ConditionalOnProperty(prefix = "notification.kafka", name = "enabled", havingValue = "true")
class FollowKafkaListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(FollowKafkaListener.class);

    private final FollowEventReader eventReader;
    private final CreateFollowNotificationUseCase createNotification;

    FollowKafkaListener(JsonMapper mapper, CreateFollowNotificationUseCase createNotification) {
        this.eventReader = new FollowEventReader(mapper);
        this.createNotification = createNotification;
    }

    @KafkaListener(topics = "${notification.kafka.follow-topic}", groupId = "${notification.kafka.follow-group-id}")
    void consume(ConsumerRecord<byte[], byte[]> record, Acknowledgment acknowledgment) {
        FollowEvent event = eventReader.read(record.key(), record.value());
        String result = event.followed()
            ? createNotification.create(event.eventId(), event.followerUuid(), event.followingUuid()).name()
            : "UNFOLLOWED";
        KafkaOffset.commit(acknowledgment);
        LOGGER.info(
            "Follow event handled: result={} topic={} partition={} offset={}",
            result,
            record.topic(),
            record.partition(),
            record.offset()
        );
    }
}
