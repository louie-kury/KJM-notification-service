package com.louiekury.notification.adapter.in.web;

import java.util.concurrent.CountDownLatch;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.servlet.AsyncHandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
class NotificationStreamReadiness implements WebMvcConfigurer, AsyncHandlerInterceptor {

    private static final String READY = NotificationStreamReadiness.class.getName();

    @Bean
    FilterRegistrationBean<NotificationStreamCommitFilter> notificationStreamCommitFilter() {
        var registration = new FilterRegistrationBean<>(new NotificationStreamCommitFilter());
        registration.addUrlPatterns(NotificationStreamController.STREAM_PATH);
        registration.setDispatcherTypes(DispatcherType.REQUEST);
        registration.setAsyncSupported(true);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    static CountDownLatch register(HttpServletRequest request) {
        var ready = new CountDownLatch(1);
        request.setAttribute(READY, ready);
        return ready;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns(NotificationStreamController.STREAM_PATH);
    }

    @Override
    public void afterConcurrentHandlingStarted(HttpServletRequest request, HttpServletResponse response,
                                              Object handler) {
        // MVC has started async processing and registered the result handler.
        if (request.getAttribute(READY) instanceof CountDownLatch ready) {
            ready.countDown();
        }
    }
}
