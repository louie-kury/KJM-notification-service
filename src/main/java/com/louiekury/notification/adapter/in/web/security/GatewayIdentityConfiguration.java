package com.louiekury.notification.adapter.in.web.security;

import java.time.Clock;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;

@Configuration(proxyBeanMethods = false)
class GatewayIdentityConfiguration {

    @Bean
    FilterRegistrationBean<GatewayIdentityFilter> gatewayIdentityFilter(ConfigurableEnvironment environment) {
        String secret = getRawProperty(environment, "notification.gateway.internal-token-secret");
        if (secret == null) {
            secret = getRawProperty(environment, "NOTIFICATION_INTERNAL_TOKEN_SECRET");
        }
        var verifier = new GatewayIdentityVerifier(secret, Clock.systemUTC());
        var registration = new FilterRegistrationBean<>(new GatewayIdentityFilter(verifier));
        registration.addUrlPatterns("/api/notifications", "/api/notifications/*");
        return registration;
    }

    private static String getRawProperty(ConfigurableEnvironment environment, String key) {
        // 내부 토큰 원문에 포함된 ${...}를 설정 자리표시자로 해석하지 않는다.
        for (var source : environment.getPropertySources()) {
            Object value = source.getProperty(key);
            if (value != null) {
                return value.toString();
            }
        }
        return null;
    }
}
