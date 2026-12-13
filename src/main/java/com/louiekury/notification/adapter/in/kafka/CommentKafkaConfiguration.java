package com.louiekury.notification.adapter.in.kafka;

import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLRecoverableException;
import java.sql.SQLTransientException;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ConsumerAwareRecordRecoverer;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer.HeaderNames.HeadersToAdd;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.RetryListener;
import org.springframework.util.backoff.FixedBackOff;

import com.louiekury.notification.adapter.in.kafka.KafkaOffset.OffsetCommitFailedException;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "notification.kafka", name = "enabled", havingValue = "true")
class CommentKafkaConfiguration {

    private static final Logger LOGGER = LoggerFactory.getLogger(CommentKafkaConfiguration.class);
    private static final long RETRY_INTERVAL_MILLIS = 1_000L;

    private final String followTopic;
    private final String postLikeTopic;
    private final String commentLikeTopic;

    CommentKafkaConfiguration(
        @Value("${notification.kafka.follow-topic}") String followTopic,
        @Value("${notification.kafka.post-like-topic}") String postLikeTopic,
        @Value("${notification.kafka.comment-like-topic}") String commentLikeTopic
    ) {
        this.followTopic = followTopic;
        this.postLikeTopic = postLikeTopic;
        this.commentLikeTopic = commentLikeTopic;
    }

    private String eventName(ConsumerRecord<?, ?> record) {
        if (commentLikeTopic.equals(record.topic())) {
            return "Comment like";
        }
        if (postLikeTopic.equals(record.topic())) {
            return "Post like";
        }
        return followTopic.equals(record.topic()) ? "Follow" : "Comment";
    }

    @Bean
    DefaultErrorHandler commentKafkaErrorHandler(KafkaTemplate<?, ?> kafkaTemplate) {
        var recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate,
                (record, failure) -> new TopicPartition(record.topic() + ".dlt", record.partition()));
        recoverer.setFailIfSendResultIsError(true);
        recoverer.excludeHeader(HeadersToAdd.EX_MSG, HeadersToAdd.EX_STACKTRACE);
        ConsumerAwareRecordRecoverer recoverProcessingFailure = (record, consumer, failure) -> {
            OffsetCommitFailedException commitFailure = findOffsetCommitFailure(failure);
            if (commitFailure != null) {
                // The event was processed successfully. A failed recovery leaves it eligible for redelivery.
                throw commitFailure;
            }
            recoverer.accept(record, consumer, failure);
        };
        var handler = new DefaultErrorHandler(recoverProcessingFailure, new FixedBackOff(RETRY_INTERVAL_MILLIS, 3L));
        handler.defaultFalse();
        handler.addRetryableExceptions(TransientDataAccessException.class, DataAccessResourceFailureException.class,
                RecoverableDataAccessException.class, SQLTransientException.class, SQLRecoverableException.class,
                SQLNonTransientConnectionException.class, OffsetCommitFailedException.class);
        handler.setCommitRecovered(true);
        handler.setResetStateOnExceptionChange(false);
        handler.setRetryListeners(new RetryListener() {
            @Override
            public void failedDelivery(ConsumerRecord<?, ?> record, Exception failure, int attempt) {
                LOGGER.warn("{} event delivery failed: topic={} partition={} offset={} attempt={} cause={}",
                        eventName(record), record.topic(), record.partition(), record.offset(), attempt,
                        causeType(failure));
            }

            @Override
            public void recovered(ConsumerRecord<?, ?> record, Exception failure) {
                LOGGER.warn("{} event published to DLT: topic={} partition={} offset={} cause={}",
                        eventName(record), record.topic(), record.partition(), record.offset(), causeType(failure));
            }

            @Override
            public void recoveryFailed(ConsumerRecord<?, ?> record, Exception failure, Exception recoveryFailure) {
                if (findOffsetCommitFailure(failure) != null) {
                    LOGGER.warn("{} event offset commit still pending: topic={} partition={} offset={}",
                            eventName(record), record.topic(), record.partition(), record.offset());
                    return;
                }
                LOGGER.error("{} event DLT publish failed: topic={} partition={} offset={} cause={}",
                        eventName(record), record.topic(), record.partition(), record.offset(),
                        causeType(recoveryFailure));
            }
        });
        return handler;
    }

    private static OffsetCommitFailedException findOffsetCommitFailure(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof OffsetCommitFailedException offsetFailure) {
                return offsetFailure;
            }
        }
        return null;
    }

    private static String causeType(Exception failure) {
        Throwable cause = failure.getCause();
        return (cause == null ? failure : cause).getClass().getSimpleName();
    }
}
