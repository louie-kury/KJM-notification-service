package com.louiekury.notification;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.springframework.web.servlet.AsyncHandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

final class SseTestDispatchBarrier implements WebMvcConfigurer {

    static final String HEADER = "X-Test-Delay-Sse-Dispatch";
    private final ConcurrentMap<String, Gate> gates = new ConcurrentHashMap<>();

    Gate register() {
        var gate = new Gate(UUID.randomUUID().toString(), new CountDownLatch(1), new CountDownLatch(1));
        gates.put(gate.key(), gate);
        return gate;
    }

    record Gate(String key, CountDownLatch waiting, CountDownLatch release) {}

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new AsyncHandlerInterceptor() {
            @Override
            public void afterConcurrentHandlingStarted(
                HttpServletRequest request, HttpServletResponse response, Object handler
            ) throws InterruptedException {
                String key = request.getHeader(HEADER);
                Gate gate = key == null ? null : gates.remove(key);
                if (gate != null) {
                    gate.waiting().countDown();
                    if (!gate.release().await(15, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timed out waiting to resume SSE dispatch");
                    }
                }
            }
        }).addPathPatterns(SseTestStream.PATH).order(Integer.MAX_VALUE);
    }
}
