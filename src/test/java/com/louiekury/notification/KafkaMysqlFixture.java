package com.louiekury.notification;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import com.louiekury.notification.adapter.in.web.security.GatewayTestToken;
import com.louiekury.notification.application.service.command.PurgeReadNotificationsService;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.aopalliance.intercept.MethodInterceptor;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AlterConfigOp;
import org.apache.kafka.clients.admin.ConfigEntry;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.consumer.CommitFailedException;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.config.ConfigResource;
import org.apache.kafka.common.errors.GroupIdNotFoundException;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.support.KafkaHeaders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

abstract class KafkaMysqlFixture {

    private static final Duration WAIT = Duration.ofSeconds(20);
    static final LocalDateTime READ_AT = LocalDateTime.of(2026, 12, 4, 0, 0);
    private static final String KAFKA_CONFIGURATION_LOGGER =
        "com.louiekury.notification.adapter.in.kafka.CommentKafkaConfiguration";

    private final EventKind kind;
    private final String topic;
    private final String otherTopic;
    private final String group;
    private final TopicPartition input;
    private final TopicPartition dlt;

    enum EventKind {
        COMMENT("Comment", ".comment.post-comment.v2"),
        FOLLOW("Follow", ".member.follow.v1"),
        POST_LIKE("Post like", ".board.post-like.v1"),
        COMMENT_LIKE("Comment like", ".comment.comment-like.v1");

        private final String logName;
        private final String topicSuffix;

        EventKind(String logName, String topicSuffix) {
            this.logName = logName;
            this.topicSuffix = topicSuffix;
        }
    }

    KafkaMysqlFixture(boolean follow) {
        this(follow ? EventKind.FOLLOW : EventKind.COMMENT);
    }

    KafkaMysqlFixture(EventKind kind) {
        this.kind = kind;
        String prefix = "notification-test-" + UUID.randomUUID();
        topic = prefix + kind.topicSuffix;
        otherTopic = prefix + ".unused";
        group = topic + "-group";
        input = new TopicPartition(topic, 0);
        dlt = new TopicPartition(topic + ".dlt", 0);
    }

    private final List<String> eventIds = new ArrayList<>();

    private Admin admin;
    private KafkaProducer<String, String> producer;
    ConfigurableApplicationContext application;
    InboxMysqlFixture database;
    private String bootstrap;

    @AfterEach
    void cleanUp() throws Exception {
        if (application != null) {
            application.close();
        }
        if (producer != null) {
            producer.close(Duration.ofSeconds(5));
        }
        if (admin != null) {
            try (Admin client = admin) {
                try {
                    client.deleteConsumerGroups(Set.of(group, otherTopic)).all().get(10, TimeUnit.SECONDS);
                } catch (ExecutionException failure) {
                    if (!(failure.getCause() instanceof GroupIdNotFoundException)) {
                        throw failure;
                    }
                }
                client.deleteTopics(List.of(topic, dlt.topic(), otherTopic)).all().get(10, TimeUnit.SECONDS);
            }
        }
        if (!eventIds.isEmpty()) {
            try (var connection = database.connect()) {
                deleteEventFixtures(connection, "DELETE FROM notification WHERE event_id = ?");
                deleteEventFixtures(connection, "DELETE FROM notification_event_receipt WHERE event_id = ?");
            }
        }
    }

    private void deleteEventFixtures(Connection connection, String sql) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            for (String eventId : eventIds) {
                statement.setString(1, eventId);
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    @Test
    @DisplayName("읽은 알림을 정리한 뒤 같은 Kafka 이벤트를 소비해도 알림이나 SSE가 생기지 않는다")
    void doesNotRecreatePurgedNotificationsOnRedelivery() throws Exception {
        start(WebApplicationType.SERVLET, 1_048_588);
        String origin = "http://127.0.0.1:" + application.getEnvironment().getRequiredProperty("local.server.port");
        Event event = event(false);
        try (var recipient = SseTestStream.open(origin, event.recipient(), Instant.now().plusSeconds(55), null)) {
            var first = send(event.key(), event.json());
            awaitCommit(first);
            recipient.assertChange();
            var original = onlyNotification(event);
            assertEquals(1, receiptCount(event));
            database.setReadAt(original.id(), LocalDateTime.now(ZoneOffset.UTC).minusDays(2).withNano(0));

            assertEquals(1, application.getBean(PurgeReadNotificationsService.class).purgeExpired());
            assertTrue(notifications(event).isEmpty());
            assertEquals(1, receiptCount(event));
            recipient.assertQuiet();

            var replay = send(event.key(), event.json());
            assertTrue(replay.offset() > first.offset());
            awaitCommit(replay);
            assertEquals(0L, dltEndOffset());
            assertTrue(notifications(event).isEmpty());
            assertEquals(0, database.unreadCount(event.recipient()));
            assertEquals(1, receiptCount(event));
            recipient.assertQuiet();
        }
    }

    @Test
    @DisplayName("첫 저장 후 오프셋 커밋이 계속 실패해도 같은 레코드를 다시 처리해 알림 한 건을 보존한다")
    void preservesNotificationWhenOffsetCommitFailsAfterSave() throws Exception {
        CommitFailures failures = new CommitFailures(input);
        start(1_048_588, failures);
        Event event = event(false);

        var sent = send(event.key(), event.json());
        assertEquals(0L, sent.offset());
        Notification original;
        try {
            assertTrue(failures.firstCommit.await(WAIT.toMillis(), TimeUnit.MILLISECONDS),
                "The first offset commit was not attempted");
            original = onlyNotification(event);
            assertEquals(event.recipient(), original.recipient());
            assertNull(original.readAt());
            assertNotProcessed(sent);
            setRead(original.id());
        } finally {
            failures.releaseFirstCommit.countDown();
        }

        awaitCommit(sent);
        assertEquals(5, failures.attempts.get(), "Expected four failed commits before the successful commit");
        assertEquals(sent.offset() + 1, committedOffset());
        assertEquals(0L, dltEndOffset());
        var persisted = onlyNotification(event);
        assertEquals(original.id(), persisted.id());
        assertEquals(READ_AT, persisted.readAt());
    }

    @Test
    @DisplayName("첫 저장이 잠금 시간 초과로 실패해도 오프셋을 보존하고 DB가 복구되면 저장한다")
    void retriesAfterTransientMysqlLockTimeout() throws Exception {
        start(1_048_588);
        Event event = event(false);
        RecordMetadata sent;
        try (Connection lock = blockInsert(event)) {
            sent = send(event.key(), event.json());
            database.awaitRowLockRequests(1);
            await("MySQL did not release the first timed-out lock request", () -> !hasRowLockWait());
            assertNotProcessed(sent);
            assertTrue(notifications(event).isEmpty());
            assertEquals(0, receiptCount(event));
            lock.rollback();
        }
        awaitCommit(sent);
        assertEquals(event.recipient(), onlyNotification(event).recipient());
        assertEquals(1, receiptCount(event));
        assertEquals(0L, dltEndOffset());
    }

    @Test
    @DisplayName("DB 재시도 소진 후 DLT로 보낸 이벤트를 같은 ID로 재발행하면 한 건 저장한다")
    void replaysAfterMysqlRetriesExhausted() throws Exception {
        start(1_048_588);
        Event event = event(false);
        ConsumerRecord<String, String> failed;
        try (Connection lock = blockInsert(event)) {
            var sent = send(event.key(), event.json());
            database.awaitRowLockRequests(1);
            assertNotProcessed(sent);
            failed = assertDltRecord(sent, event.key(), event.json());
            awaitCommit(sent);
            assertTrue(notifications(event).isEmpty());
            lock.rollback();
        }
        awaitCommit(send(failed.key(), failed.value()));
        assertEquals(event.recipient(), onlyNotification(event).recipient());
    }

    @Test
    @DisplayName("DLT 발행이 실패하면 원본 오프셋을 유지하고 발행 복구 후에만 진행한다")
    void doesNotCommitWhenDeadLetterPublishFails() throws Exception {
        start(128);
        Event event = event(true);
        var seed = send(event.key(), event.json());
        awaitCommit(seed);
        String malformed = "not-json-" + "x".repeat(2048);
        Logger logger = (Logger) LoggerFactory.getLogger(KAFKA_CONFIGURATION_LOGGER);
        CountDownLatch failedPublish = new CountDownLatch(1);
        AppenderBase<ILoggingEvent> failures = new AppenderBase<>() {
            @Override
            protected void append(ILoggingEvent log) {
                if (log.getFormattedMessage().contains(kind.logName + " event DLT publish failed")) {
                    failedPublish.countDown();
                }
            }
        };
        failures.start();
        logger.addAppender(failures);
        try {
            var sent = send(event.key(), malformed);
            assertTrue(failedPublish.await(WAIT.toMillis(), TimeUnit.MILLISECONDS),
                "The failed DLT publish was not observed");
            assertNotProcessed(sent);
            assertEquals(0L, dltEndOffset());

            setDltMaximumBytes(1_048_588);
            assertDltRecord(sent, event.key(), malformed);
            awaitCommit(sent);
        } finally {
            logger.detachAppender(failures);
            failures.stop();
        }
    }

    @Test
    @DisplayName("Kafka 신규 알림을 DB에 저장한 뒤 수신자에게만 신호를 보내고 중복과 자기 알림은 건너뛴다")
    void signalsOnlyForNewlyPersistedKafkaNotification() throws Exception {
        start(WebApplicationType.SERVLET, 1_048_588);
        String origin = "http://127.0.0.1:" + application.getEnvironment().getRequiredProperty("local.server.port");
        Event event = event(false);
        Event seed = event(true);
        Event self = new Event(seed.id(), seed.post(), seed.comment(), event.recipient(), event.recipient());
        Instant expiry = Instant.now().plusSeconds(55);
        try (var recipient = SseTestStream.open(origin, event.recipient(), expiry, null);
             var actor = SseTestStream.open(origin, event.actor(), expiry, null)) {
            SseTestStream.open(origin, event.recipient(), expiry, null).close();
            RecordMetadata first;
            try (Connection lock = blockInsert(event)) {
                first = send(event.key(), event.json());
                database.awaitRowLockRequests(1);
                await("Expected MySQL insert to time out", () -> !hasRowLockWait());
                assertNotProcessed(first);
                assertTrue(notifications(event).isEmpty());
                recipient.assertQuiet();
                lock.rollback();
            }
            recipient.assertChange();
            assertEquals(event.recipient(), onlyNotification(event).recipient());
            awaitCommit(first);
            awaitCommit(send(event.key(), event.json()));
            awaitCommit(send(self.key(), self.json()));
            assertEquals(0, notifications(self).size());
            assertEquals(1, notifications(event).size());
            assertEquals(1, database.unreadCount(event.recipient()));
            recipient.assertQuiet();
            actor.assertQuiet();
        }
    }

    void start(int dltMaximumBytes, BeanPostProcessor... postProcessors) throws Exception {
        start(WebApplicationType.NONE, dltMaximumBytes, postProcessors);
    }

    void start(WebApplicationType web, int dltMaximumBytes, BeanPostProcessor... postProcessors) throws Exception {
        prepareBroker(dltMaximumBytes);
        startConsumers(web, postProcessors);
    }

    void prepareBroker(int dltMaximumBytes) throws Exception {
        bootstrap = System.getenv("NOTIFICATION_TEST_KAFKA_BOOTSTRAP_SERVERS");
        if (!bootstrap.matches("127\\.0\\.0\\.1:[0-9]+")) {
            throw new IllegalArgumentException("Use a dedicated loopback Kafka broker at 127.0.0.1");
        }
        database = InboxMysqlFixture.fromEnvironment();
        database.prepareSchema();
        admin = Admin.create(Map.of("bootstrap.servers", bootstrap));
        admin.createTopics(List.of(
                new NewTopic(topic, 1, (short) 1),
                new NewTopic(otherTopic, 1, (short) 1),
                new NewTopic(dlt.topic(), 1, (short) 1)
                    .configs(Map.of("max.message.bytes", Integer.toString(dltMaximumBytes)))))
            .all().get(10, TimeUnit.SECONDS);
        producer = new KafkaProducer<>(Map.of("bootstrap.servers", bootstrap),
            new StringSerializer(), new StringSerializer());
    }

    void startConsumers(WebApplicationType web, BeanPostProcessor... postProcessors) {
        Map<String, Object> settings = Map.ofEntries(
            Map.entry("spring.datasource.url", database.url()),
            Map.entry("spring.datasource.username", database.user()),
            Map.entry("spring.datasource.password", database.password()),
            Map.entry("spring.datasource.hikari.connection-init-sql",
                "SET SESSION innodb_lock_wait_timeout = 1, lc_messages = 'ja_JP'"),
            Map.entry("spring.kafka.bootstrap-servers", bootstrap),
            Map.entry("spring.kafka.producer.properties.delivery.timeout.ms", "3000"),
            Map.entry("spring.kafka.producer.properties.request.timeout.ms", "1000"),
            Map.entry("notification.kafka.enabled", true),
            Map.entry("notification.kafka.comment-topic", kind == EventKind.COMMENT ? topic : otherTopic),
            Map.entry("notification.kafka.comment-group-id", kind == EventKind.COMMENT ? group : otherTopic),
            Map.entry("notification.kafka.follow-topic", kind == EventKind.FOLLOW ? topic : otherTopic),
            Map.entry("notification.kafka.follow-group-id", kind == EventKind.FOLLOW ? group : otherTopic),
            Map.entry("notification.kafka.post-like-enabled", kind == EventKind.POST_LIKE),
            Map.entry("notification.kafka.post-like-topic", kind == EventKind.POST_LIKE ? topic : otherTopic),
            Map.entry("notification.kafka.post-like-group-id", group),
            Map.entry("notification.kafka.comment-like-enabled", kind == EventKind.COMMENT_LIKE),
            Map.entry("notification.kafka.comment-like-topic", kind == EventKind.COMMENT_LIKE ? topic : otherTopic),
            Map.entry("notification.kafka.comment-like-group-id", group),
            Map.entry("server.port", "0"),
            Map.entry("server.address", "127.0.0.1"),
            Map.entry("notification.gateway.internal-token-secret", GatewayTestToken.RAW_SECRET),
            Map.entry("eureka.client.enabled", false));
        application = new SpringApplicationBuilder(NotificationApplication.class)
            .web(web)
            .initializers(context -> {
                context.getEnvironment().getPropertySources()
                    .addFirst(new MapPropertySource("notificationKafkaMysqlIntegration", settings));
                for (BeanPostProcessor processor : postProcessors) {
                    context.getBeanFactory().addBeanPostProcessor(processor);
                }
            })
            .run();
    }

    RecordMetadata send(String key, String value) throws Exception {
        return producer.send(new ProducerRecord<>(topic, key, value)).get(10, TimeUnit.SECONDS);
    }

    void awaitCommit(RecordMetadata record) throws Exception {
        await("Expected group to commit past " + record.offset(), () -> committedOffset() > record.offset());
    }

    private void assertNotProcessed(RecordMetadata record) throws Exception {
        assertTrue(committedOffset() <= record.offset(), "The input offset advanced before success");
    }

    private long committedOffset() throws Exception {
        var committed = admin.listConsumerGroupOffsets(group).partitionsToOffsetAndMetadata()
            .get(3, TimeUnit.SECONDS).get(input);
        return committed == null ? -1 : committed.offset();
    }

    long dltEndOffset() throws Exception {
        return admin.listOffsets(Map.of(dlt, OffsetSpec.latest()))
            .partitionResult(dlt).get(3, TimeUnit.SECONDS).offset();
    }

    ConsumerRecord<String, String> assertDltRecord(RecordMetadata inputRecord, String key, String value) {
        try (var consumer = new KafkaConsumer<>(Map.of("bootstrap.servers", bootstrap),
            new StringDeserializer(), new StringDeserializer())) {
            consumer.assign(List.of(dlt));
            consumer.seekToBeginning(List.of(dlt));
            long deadline = System.nanoTime() + WAIT.toNanos();
            while (System.nanoTime() < deadline) {
                for (var record : consumer.poll(Duration.ofMillis(250))) {
                    var originalOffset = record.headers().lastHeader(KafkaHeaders.DLT_ORIGINAL_OFFSET);
                    if (originalOffset == null || ByteBuffer.wrap(originalOffset.value()).getLong() != inputRecord.offset()) {
                        continue;
                    }
                    assertEquals(key, record.key());
                    assertEquals(value, record.value());
                    assertEquals(topic, new String(record.headers().lastHeader(KafkaHeaders.DLT_ORIGINAL_TOPIC).value(),
                        StandardCharsets.UTF_8));
                    assertEquals(inputRecord.partition(), ByteBuffer.wrap(record.headers()
                        .lastHeader(KafkaHeaders.DLT_ORIGINAL_PARTITION).value()).getInt());
                    assertNotNull(record.headers().lastHeader(KafkaHeaders.DLT_EXCEPTION_FQCN));
                    return record;
                }
            }
        }
        return fail("No DLT record for input offset " + inputRecord.offset());
    }

    private void setDltMaximumBytes(int maximum) throws Exception {
        var change = new AlterConfigOp(new ConfigEntry("max.message.bytes", Integer.toString(maximum)),
            AlterConfigOp.OpType.SET);
        admin.incrementalAlterConfigs(Map.of(new ConfigResource(ConfigResource.Type.TOPIC, dlt.topic()),
            List.of(change))).all().get(10, TimeUnit.SECONDS);
    }

    private Connection blockInsert(Event event) throws SQLException {
        var connection = database.connect();
        try {
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            connection.setAutoCommit(false);
            try (var statement = connection.prepareStatement("""
                SELECT id FROM notification FORCE INDEX (uk_notification_event)
                WHERE recipient_uuid = ? AND event_id = ? FOR UPDATE
                """)) {
                statement.setString(1, event.recipient());
                statement.setString(2, event.id());
                try (var result = statement.executeQuery()) {
                    assertFalse(result.next(), "Fixture event already exists");
                }
            }
            return connection;
        } catch (SQLException | RuntimeException | AssertionError error) {
            connection.close();
            throw error;
        }
    }

    private boolean hasRowLockWait() throws SQLException {
        try (var connection = database.connect(); var statement = connection.prepareStatement("""
            SELECT 1 FROM performance_schema.data_lock_waits waiting
            JOIN performance_schema.data_locks locks
              ON locks.ENGINE_LOCK_ID = waiting.REQUESTING_ENGINE_LOCK_ID
            WHERE locks.OBJECT_SCHEMA = DATABASE() AND locks.OBJECT_NAME = 'notification'
            LIMIT 1
            """); var result = statement.executeQuery()) {
            return result.next();
        }
    }

    List<Notification> notifications(Event event) throws SQLException {
        try (var connection = database.connect(); var query = connection.prepareStatement("""
            SELECT uuid, recipient_uuid, actor_uuid, type, target_type, target_uuid, read_at
            FROM notification WHERE event_id = ?
            """)) {
            query.setString(1, event.id());
            try (var rows = query.executeQuery()) {
                var found = new ArrayList<Notification>();
                while (rows.next()) {
                    found.add(new Notification(rows.getString("uuid"), rows.getString("recipient_uuid"),
                        rows.getString("actor_uuid"), rows.getString("type"), rows.getString("target_type"),
                        rows.getString("target_uuid"), rows.getObject("read_at", LocalDateTime.class)));
                }
                return found;
            }
        }
    }

    Notification onlyNotification(Event event) throws SQLException {
        var found = notifications(event);
        assertEquals(1, found.size(), "Expected exactly one row for this event across all recipients");
        return found.get(0);
    }

    int receiptCount(Event event) throws SQLException {
        try (var connection = database.connect(); var query = connection.prepareStatement("""
            SELECT COUNT(*) FROM notification_event_receipt WHERE recipient_uuid = ? AND event_id = ?
            """)) {
            query.setString(1, event.recipient());
            query.setString(2, event.id());
            try (var rows = query.executeQuery()) {
                assertTrue(rows.next());
                return rows.getInt(1);
            }
        }
    }

    void setRead(String id) throws SQLException {
        database.setReadAt(id, READ_AT);
    }

    Event event(boolean self) {
        String id = UUID.randomUUID().toString();
        eventIds.add(id);
        String author = UUID.randomUUID().toString();
        return new Event(id, UUID.randomUUID().toString(), UUID.randomUUID().toString(), author,
            self ? author : UUID.randomUUID().toString());
    }

    private static void await(String message, Condition condition) throws Exception {
        long deadline = System.nanoTime() + WAIT.toNanos();
        do {
            if (condition.test()) {
                return;
            }
            Thread.sleep(50);
        } while (System.nanoTime() < deadline);
        fail(message);
    }

    @FunctionalInterface
    private interface Condition {
        boolean test() throws Exception;
    }

    private static final class CommitFailures implements BeanPostProcessor {
        private final TopicPartition partition;
        private final AtomicInteger attempts = new AtomicInteger();
        private final CountDownLatch firstCommit = new CountDownLatch(1);
        private final CountDownLatch releaseFirstCommit = new CountDownLatch(1);

        private CommitFailures(TopicPartition partition) {
            this.partition = partition;
        }

        @Override
        public Object postProcessAfterInitialization(Object bean, String beanName) {
            if (bean instanceof DefaultKafkaConsumerFactory<?, ?> factory) {
                factory.addPostProcessor(this::wrapConsumer);
            }
            return bean;
        }

        @SuppressWarnings("unchecked")
        private <K, V> Consumer<K, V> wrapConsumer(Consumer<K, V> consumer) {
            ProxyFactory proxy = new ProxyFactory(consumer);
            proxy.addAdvice((MethodInterceptor) invocation -> {
                if (invocation.getMethod().getName().equals("commitSync")
                    && invocation.getArguments().length > 0
                    && invocation.getArguments()[0] instanceof Map<?, ?> offsets
                    && offsets.get(partition) instanceof OffsetAndMetadata offset
                    && offset.offset() == 1L) {
                    int attempt = attempts.incrementAndGet();
                    if (attempt == 1) {
                        firstCommit.countDown();
                        if (!releaseFirstCommit.await(WAIT.toMillis(), TimeUnit.MILLISECONDS)) {
                            throw new IllegalStateException("The test did not release the first commit");
                        }
                    }
                    if (attempt <= 4) {
                        throw new CommitFailedException("Injected offset commit failure");
                    }
                }
                return invocation.proceed();
            });
            return (Consumer<K, V>) proxy.getProxy();
        }
    }

    final class Event {
        private final String id;
        private final String post;
        private final String comment;
        private final String actor;
        private final String recipient;

        Event(String id, String post, String comment, String actor, String recipient) {
            this.id = id;
            this.post = post;
            this.comment = comment;
            this.actor = actor;
            this.recipient = recipient;
        }

        String id() {
            return id;
        }

        String post() {
            return post;
        }

        String comment() {
            return comment;
        }

        String actor() {
            return actor;
        }

        String recipient() {
            return recipient;
        }

        String key() {
            return switch (kind) {
                case COMMENT, COMMENT_LIKE -> comment;
                case FOLLOW -> actor;
                case POST_LIKE -> post;
            };
        }

        String followJson(String action) {
            return """
                {"eventId":"%s","eventType":"member.follow.%s","aggregateUuid":"%s",
                 "occurredAt":"2026-12-11T01:00:00Z","payload":{"followerUuid":"%s","followingUuid":"%s"}}
                """.formatted(id, action, actor, actor, recipient);
        }

        String json() {
            return switch (kind) {
                case COMMENT -> commentJson(null);
                case FOLLOW -> followJson("followed");
                case POST_LIKE -> """
                    {"eventId":"%s","eventType":"board.post-like.confirmed","aggregateUuid":"%s",
                     "occurredAt":"2026-12-13T03:00:00.000000Z","payload":{"actorUuid":"%s","authorUuid":"%s"}}
                    """.formatted(id, post, actor, recipient);
                case COMMENT_LIKE -> """
                    {"eventId":"%s","eventType":"comment.comment-like.confirmed","aggregateUuid":"%s",
                     "occurredAt":"2026-12-13T03:00:00Z",
                     "payload":{"actorUuid":"%s","authorUuid":"%s","postUuid":"%s"}}
                    """.formatted(id, comment, actor, recipient, post);
            };
        }

        String commentJson(String parent) {
            String receiver = parent == null
                ? "\"parentCommentUuid\":null,\"postAuthorUuid\":\"%s\"".formatted(recipient)
                : "\"parentCommentUuid\":\"%s\",\"parentCommentAuthorUuid\":\"%s\"".formatted(parent, recipient);
            return """
                {"eventId":"%s","eventType":"comment.post-comment.created","aggregateUuid":"%s",
                 "occurredAt":"2026-12-11T09:22:10.082339Z",
                 "payload":{"postUuid":"%s","commentUuid":"%s","commentAuthorUuid":"%s",%s}}
                """.formatted(id, comment, post, comment, actor, receiver);
        }
    }

    static final class Notification {
        private final String id;
        private final String recipient;
        private final String actor;
        private final String type;
        private final String targetType;
        private final String target;
        private final LocalDateTime readAt;

        private Notification(String id, String recipient, String actor, String type, String targetType,
                             String target, LocalDateTime readAt) {
            this.id = id;
            this.recipient = recipient;
            this.actor = actor;
            this.type = type;
            this.targetType = targetType;
            this.target = target;
            this.readAt = readAt;
        }

        String id() {
            return id;
        }

        String recipient() {
            return recipient;
        }

        String actor() {
            return actor;
        }

        String type() {
            return type;
        }

        String targetType() {
            return targetType;
        }

        String target() {
            return target;
        }

        LocalDateTime readAt() {
            return readAt;
        }
    }
}
