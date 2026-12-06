package com.louiekury.notification;

import com.louiekury.notification.adapter.in.web.security.GatewayTestToken;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SseTestStream implements AutoCloseable {

    static final String PATH = "/api/notifications/stream";
    private static final HttpClient CLIENT = HttpClient.newHttpClient();
    private static final List<String> END = List.of("<EOF>");
    private static final String IO_ERROR = "<IO_ERROR>";
    private final BlockingQueue<List<String>> frames = new LinkedBlockingQueue<>();
    private final InputStream body;

    static SseTestStream open(String origin, String subject, Instant expiresAt, String lastId, String... headers)
        throws Exception {
        var request = HttpRequest.newBuilder(URI.create(origin + PATH)).timeout(Duration.ofSeconds(8))
            .header("Accept", "text/event-stream")
            .header("X-Account-Id", subject)
            .header("X-Internal-Token", GatewayTestToken.forAccountUntil(subject, expiresAt));
        if (headers.length > 0) {
            request.headers(headers);
        }
        if (lastId != null) {
            request.header("Last-Event-ID", lastId);
        }
        var response = CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
        try {
            assertEquals(200, response.statusCode());
            assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("text/event-stream"));
            var connection = new SseTestStream(response.body());
            connection.assertComment(5);
            return connection;
        } catch (AssertionError | Exception failure) {
            response.body().close();
            throw failure;
        }
    }

    private SseTestStream(InputStream body) {
        this.body = body;
        Thread reader = new Thread(this::readFrames, "test-sse-reader");
        reader.setDaemon(true);
        reader.start();
    }

    private void readFrames() {
        try (var reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
            List<String> frame = new ArrayList<>();
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.isEmpty()) {
                    frame.add(line);
                } else if (!frame.isEmpty()) {
                    frames.add(List.copyOf(frame));
                    frame.clear();
                }
            }
            if (!frame.isEmpty()) {
                frames.add(List.copyOf(frame));
            }
            frames.add(END);
        } catch (IOException failure) {
            frames.add(List.of(IO_ERROR, failure.toString()));
        }
    }

    void assertComment(int timeoutSeconds) throws InterruptedException {
        List<String> frame = next(timeoutSeconds);
        assertTrue(frame.stream().allMatch(line -> line.startsWith(":")), frame::toString);
    }

    void assertChange() throws InterruptedException {
        List<String> frame = next(5);
        assertEquals(List.of("event:UNREAD_COUNT_CHANGED", "data:{}"),
            frame.stream().map(line -> line.replaceFirst(": ", ":")).toList());
    }

    void assertQuiet() throws InterruptedException {
        assertNull(frames.poll(350, TimeUnit.MILLISECONDS), "Unexpected SSE frame");
    }

    void assertDisconnected(int timeoutSeconds) throws InterruptedException {
        var frame = next(timeoutSeconds);
        assertTrue(frame.equals(END) || frame.get(0).equals(IO_ERROR), frame::toString);
    }

    void assertEnd(int timeoutSeconds) throws InterruptedException {
        assertEquals(END, next(timeoutSeconds));
    }

    private List<String> next(int timeoutSeconds) throws InterruptedException {
        var frame = frames.poll(timeoutSeconds, TimeUnit.SECONDS);
        assertNotNull(frame, "Timed out waiting for an SSE frame");
        return frame;
    }

    @Override
    public void close() throws IOException {
        body.close();
    }
}
