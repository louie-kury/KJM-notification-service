package com.louiekury.notification.adapter.in.web.security;

import java.time.Clock;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class GatewayIdentityConfiguration {

    @Bean
    FilterRegistrationBean<GatewayIdentityFilter> gatewayIdentityFilter(
            @Value("${notification.gateway.internal-token-secret}") String secret) {
        var verifier = new GatewayIdentityVerifier(secret, Clock.systemUTC());
        var registration = new FilterRegistrationBean<>(new GatewayIdentityFilter(verifier));
        registration.addUrlPatterns("/api/notifications", "/api/notifications/*");
        return registration;
    }
}
