package com.louiekury.notification;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.cloud.netflix.eureka.EurekaClientConfigBean;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EurekaConfigurationTest {

    @Test
    @DisplayName("기본 설정은 Compose 레지스트리 주소로 유레카 등록을 활성화한다")
    void enablesEurekaByDefaultWithTheComposeRegistryUrl() {
        var environment = loadConfiguration(Map.of());

        assertTrue(environment.getRequiredProperty("eureka.client.enabled", Boolean.class));
        assertEquals("http://eureka:8761/eureka/", registryUrl(environment));
    }

    @Test
    @DisplayName("활성화 설정 없이도 지정한 유레카 기본 영역 주소를 사용한다")
    void usesExplicitDefaultZoneWithoutAnEnableFlag() {
        var environment = loadConfiguration(
            Map.of(
                "EUREKA_CLIENT_SERVICEURL_DEFAULTZONE",
                "http://override:8761/eureka/"
            )
        );

        assertTrue(environment.getRequiredProperty("eureka.client.enabled", Boolean.class));
        assertEquals("http://override:8761/eureka/", registryUrl(environment));
    }

    @Test
    @DisplayName("유레카 등록 비활성화와 기존 레지스트리 주소 설정을 유지한다")
    void preservesTheExplicitOptOutAndExistingRegistryOverride() {
        var environment = loadConfiguration(
            Map.of(
                "NOTIFICATION_EUREKA_ENABLED",
                "false",
                "EUREKA_SERVER_URL",
                "http://custom-eureka:8761/eureka/"
            )
        );

        assertFalse(environment.getRequiredProperty("eureka.client.enabled", Boolean.class));
        assertEquals("http://custom-eureka:8761/eureka/", registryUrl(environment));
    }

    private static StandardEnvironment loadConfiguration(Map<String, Object> variables) {
        var environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        String name = StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME;
        environment.getPropertySources().replace(name, new SystemEnvironmentPropertySource(name, variables));
        environment.getPropertySources().addFirst(
            new MapPropertySource("bundledConfiguration", Map.of("spring.config.location", "classpath:/"))
        );
        ConfigDataEnvironmentPostProcessor.applyTo(environment);
        return environment;
    }

    private static String registryUrl(StandardEnvironment environment) {
        return Binder.get(environment).bind("eureka.client", Bindable.of(EurekaClientConfigBean.class))
            .get().getServiceUrl().get("defaultZone");
    }
}
