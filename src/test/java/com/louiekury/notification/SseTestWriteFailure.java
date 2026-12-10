package com.louiekury.notification;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.ServletResponseWrapper;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.filter.OncePerRequestFilter;

@Order(Ordered.LOWEST_PRECEDENCE)
final class SseTestWriteFailure extends OncePerRequestFilter {
    static final String HEADER = "X-Test-Sse-Write-Failure";
    private final ConcurrentHashMap<String, WriteProbe> pending = new ConcurrentHashMap<>();

    private enum Step { HEADER_FLUSH, BODY_WRITE }

    private interface WriteProbe {
        void observe(Step step, HttpServletResponse response) throws IOException;
    }

    record Barrier(String key, AtomicReference<Boolean> committed, CountDownLatch entered, CountDownLatch release) {}

    Barrier pauseFirstWrite() {
        return pause(Step.BODY_WRITE);
    }

    Barrier pauseHeaderFlush() {
        return pause(Step.HEADER_FLUSH);
    }

    private Barrier pause(Step target) {
        var first = new Barrier(UUID.randomUUID().toString(), new AtomicReference<>(),
            new CountDownLatch(1), new CountDownLatch(1));
        pending.put(first.key(), (step, response) -> {
            if (step == target && first.committed().compareAndSet(null, response.isCommitted())) {
                var delegates = new ArrayList<String>();
                ServletResponse cursor = response;
                while (cursor instanceof ServletResponseWrapper wrapper) {
                    delegates.add(cursor.getClass().getName());
                    cursor = wrapper.getResponse();
                }
                delegates.add(cursor.getClass().getName());
                System.out.printf("SSE before %s: committed=%s, delegate order=%s%n",
                    step, first.committed().get(), delegates);
                first.entered().countDown();
                try {
                    if (!first.release().await(15, TimeUnit.SECONDS)) {
                        throw new IOException("Timed out waiting to resume servlet response at " + target);
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException(interrupted);
                }
            }
        });
        return first;
    }

    record Fault(String key, AtomicBoolean armed, CountDownLatch failed) {}

    Fault register() {
        var fault = new Fault(UUID.randomUUID().toString(), new AtomicBoolean(), new CountDownLatch(1));
        pending.put(fault.key(), (step, response) -> {
            if (step == Step.BODY_WRITE && fault.armed().get()) {
                fault.failed().countDown();
                throw new IOException("Simulated client disconnect on servlet output");
            }
        });
        return fault;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
        String key = request.getHeader(HEADER);
        WriteProbe probe = key == null ? null : pending.remove(key);
        if (probe == null) {
            chain.doFilter(request, response);
            return;
        }
        chain.doFilter(request, new HttpServletResponseWrapper(response) {
            @Override
            public void flushBuffer() throws IOException {
                probe.observe(Step.HEADER_FLUSH, response);
                super.flushBuffer();
            }

            @Override
            public ServletOutputStream getOutputStream() throws IOException {
                return new ProbedOutput(super.getOutputStream(), probe, response);
            }
        });
    }

    private static final class ProbedOutput extends ServletOutputStream {
        private final ServletOutputStream delegate;
        private final WriteProbe probe;
        private final HttpServletResponse response;

        ProbedOutput(ServletOutputStream delegate, WriteProbe probe, HttpServletResponse response) {
            this.delegate = delegate;
            this.probe = probe;
            this.response = response;
        }

        @Override
        public void write(int value) throws IOException {
            probe.observe(Step.BODY_WRITE, response);
            delegate.write(value);
        }

        @Override
        public void write(byte[] data, int offset, int length) throws IOException {
            probe.observe(Step.BODY_WRITE, response);
            delegate.write(data, offset, length);
        }

        @Override
        public void flush() throws IOException {
            delegate.flush();
        }

        @Override
        public boolean isReady() {
            return delegate.isReady();
        }

        @Override
        public void setWriteListener(WriteListener listener) {
            delegate.setWriteListener(listener);
        }
    }
}
