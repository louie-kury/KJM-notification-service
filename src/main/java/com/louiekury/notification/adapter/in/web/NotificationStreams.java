package com.louiekury.notification.adapter.in.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.annotation.PreDestroy;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.context.request.async.DeferredResult;

import com.louiekury.notification.adapter.in.web.exception.WebErrorCode;
import com.louiekury.notification.adapter.in.web.exception.WebRequestException;
import com.louiekury.notification.adapter.in.web.security.GatewayIdentity;
import com.louiekury.notification.application.service.command.UnreadCountChanged;

@Component
class NotificationStreams {

    private static final Duration HEARTBEAT_INTERVAL = Duration.ofSeconds(30);
    private static final byte[] CONNECTED = ":connected\n\n".getBytes(StandardCharsets.UTF_8);
    private static final byte[] HEARTBEAT = ":heartbeat\n\n".getBytes(StandardCharsets.UTF_8);
    private static final byte[] CHANGED = "event:UNREAD_COUNT_CHANGED\ndata:{}\n\n".getBytes(StandardCharsets.UTF_8);
    private final ConcurrentHashMap<UUID, Set<Connection>> byRecipient = new ConcurrentHashMap<>();
    private final ThreadPoolExecutor writers;

    NotificationStreams(@Value("${notification.stream.max-connections:64}") int maxConnections) {
        writers = new ThreadPoolExecutor(0, maxConnections, 60, TimeUnit.SECONDS,
                new SynchronousQueue<>(), task -> {
                    var thread = new Thread(task, "notification-sse-writer");
                    thread.setDaemon(true);
                    return thread;
                });
    }

    DeferredResult<Void> open(GatewayIdentity identity, CountDownLatch responseReady, HttpServletResponse response) {
        long remainingMillis = Duration.between(Instant.now(), identity.expiresAt()).toMillis();
        if (remainingMillis <= 0) {
            throw new WebRequestException(WebErrorCode.UNAUTHORIZED);
        }

        // The writer closes at exp. The servlet timeout also covers a stalled network write.
        var connection = new Connection(identity, responseReady, response, remainingMillis);

        byRecipient.compute(identity.accountId(), (recipient, connections) -> {
            if (connections == null) {
                connections = ConcurrentHashMap.newKeySet();
            }
            connections.add(connection);
            return connections;
        });
        try {
            writers.execute(connection::write);
        } catch (RejectedExecutionException unavailable) {
            connection.stop(State.HANDLED);
            throw new WebRequestException(WebErrorCode.NOTIFICATION_STREAM_UNAVAILABLE);
        }
        return connection.result;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onUnreadCountChanged(UnreadCountChanged event) {
        for (var connection : byRecipient.getOrDefault(event.recipientId(), Set.of())) {
            connection.notifyChanged();
        }
    }

    @PreDestroy
    void shutdown() {
        writers.shutdownNow();
        byRecipient.values().forEach(connections -> connections.forEach(connection -> connection.stop(State.UNAVAILABLE)));
    }

    private enum Signal { CHANGED, CLOSE }
    private enum State { WAITING, STREAMING, EXPIRED, UNAVAILABLE, HANDLED }

    private final class Connection {
        private final GatewayIdentity identity;
        private final CountDownLatch responseReady;
        private final HttpServletResponse response;
        private final DeferredResult<Void> result;
        private final AtomicReference<State> state = new AtomicReference<>(State.WAITING);
        private final ArrayBlockingQueue<Signal> pending = new ArrayBlockingQueue<>(32);

        Connection(GatewayIdentity identity, CountDownLatch responseReady, HttpServletResponse response, long timeout) {
            this.identity = identity;
            this.responseReady = responseReady;
            this.response = response;
            this.result = new DeferredResult<>(timeout, () -> response.isCommitted() ? null : failure(state.get()));
            result.onTimeout(() -> stop(State.EXPIRED));
            result.onCompletion(() -> stop(State.HANDLED));
            result.onError(error -> stop(State.HANDLED));
        }

        void notifyChanged() {
            if (!pending.offer(Signal.CHANGED)) {
                // Let a lagging client reconnect and read the current DB state.
                stop(State.UNAVAILABLE);
            }
        }

        void write() {
            try {
                long timeToExpiry = Duration.between(Instant.now(), identity.expiresAt()).toNanos();
                if (!responseReady.await(timeToExpiry, TimeUnit.NANOSECONDS) || state.get() != State.WAITING) {
                    return;
                }
                NotificationStreamCommitFilter.flushHeaders(response, this::claimCommit);
                if (!active()) {
                    return;
                }
                ServletOutputStream output = response.getOutputStream();
                send(output, CONNECTED);
                Instant heartbeat = Instant.now().plus(HEARTBEAT_INTERVAL);
                while (active()) {
                    Instant now = Instant.now();
                    if (!now.isBefore(heartbeat)) {
                        send(output, HEARTBEAT);
                        heartbeat = Instant.now().plus(HEARTBEAT_INTERVAL);
                    }
                    Instant deadline = heartbeat.isBefore(identity.expiresAt()) ? heartbeat : identity.expiresAt();
                    long waitNanos = Duration.between(Instant.now(), deadline).toNanos();
                    Signal signal = pending.poll(waitNanos, TimeUnit.NANOSECONDS);
                    if (signal == Signal.CHANGED) {
                        send(output, CHANGED);
                    }
                }
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                stop(State.UNAVAILABLE);
            } catch (IOException | IllegalStateException unavailable) {
                stop(State.UNAVAILABLE);
            } finally {
                stop(State.EXPIRED);
                finish(state.get());
            }
        }

        private boolean claimCommit() {
            if (state.get() != State.WAITING) {
                return false;
            }
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            response.setContentType(MediaType.TEXT_EVENT_STREAM_VALUE);
            if (!Instant.now().isBefore(identity.expiresAt())) {
                stop(State.EXPIRED);
                return false;
            }
            return state.compareAndSet(State.WAITING, State.STREAMING);
        }

        private boolean active() {
            return state.get() == State.STREAMING && Instant.now().isBefore(identity.expiresAt());
        }

        private void send(ServletOutputStream output, byte[] frame) throws IOException {
            if (active()) {
                output.write(frame);
                output.flush();
            }
        }

        private void finish(State reason) {
            if (reason == State.HANDLED || result.isSetOrExpired()) {
                return;
            }
            if (response.isCommitted()) {
                result.setResult(null);
            } else {
                result.setErrorResult(failure(reason));
            }
        }

        private WebRequestException failure(State reason) {
            return new WebRequestException(reason == State.EXPIRED
                    ? WebErrorCode.UNAUTHORIZED : WebErrorCode.NOTIFICATION_STREAM_UNAVAILABLE);
        }

        void stop(State reason) {
            State previous = reason == State.HANDLED ? state.getAndSet(reason) : state.getAndUpdate(current ->
                    current == State.WAITING || current == State.STREAMING ? reason : current);
            if (previous == State.WAITING || previous == State.STREAMING) {
                byRecipient.computeIfPresent(identity.accountId(), (recipient, connections) -> {
                    connections.remove(this);
                    return connections.isEmpty() ? null : connections;
                });
                pending.clear();
                pending.offer(Signal.CLOSE);
                responseReady.countDown();
            }
        }
    }
}
