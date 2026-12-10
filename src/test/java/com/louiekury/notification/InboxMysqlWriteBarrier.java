package com.louiekury.notification;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.aopalliance.intercept.MethodInterceptor;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import com.louiekury.notification.application.port.out.NotificationRepositoryPort;

class InboxMysqlWriteBarrier {

    private final AtomicReference<Gate> nextWrite = new AtomicReference<>();

    Gate pauseFirstBulkWrite(UUID recipient) {
        Gate gate = new Gate(recipient, new CountDownLatch(1), new CountDownLatch(1));
        nextWrite.set(gate);
        return gate;
    }

    @Bean
    @Primary
    NotificationRepositoryPort gatedRepository(
        @Qualifier("notificationRepositoryAdapter") NotificationRepositoryPort delegate
    ) {
        ProxyFactory proxy = new ProxyFactory(delegate);
        proxy.addAdvice((MethodInterceptor) invocation -> {
            Object result = invocation.proceed();
            Gate gate = nextWrite.get();
            if (gate != null && "markRead".equals(invocation.getMethod().getName())
                && result instanceof Integer updated && updated > 0
                && gate.recipient().equals(invocation.getArguments()[0])
                && nextWrite.compareAndSet(gate, null)) {
                gate.writeCompleted().countDown();
                if (!gate.continueRequest().await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("The integration test did not release the write barrier");
                }
            }
            return result;
        });
        return (NotificationRepositoryPort) proxy.getProxy();
    }

    record Gate(UUID recipient, CountDownLatch writeCompleted, CountDownLatch continueRequest)
        implements AutoCloseable {

        boolean awaitFirstWrite() throws InterruptedException {
            return writeCompleted.await(5, TimeUnit.SECONDS);
        }

        @Override
        public void close() {
            continueRequest.countDown();
        }
    }
}
