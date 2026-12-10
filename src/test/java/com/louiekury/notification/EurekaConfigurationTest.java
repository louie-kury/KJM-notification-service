package com.louiekury.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.cloud.netflix.eureka.EurekaClientConfigBean;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

class EurekaConfigurationTest {

    @Test
    void enablesEurekaByDefaultWithTheLocalRegistryUrl() {
        var environment = loadConfiguration(Map.of());

        assertTrue(environment.getRequiredProperty("eureka.client.enabled", Boolean.class));
        assertEquals("http://localhost:8761/eureka/", registryUrl(environment));
    }

    @Test
    void usesTheTeamComposeRegistryWithoutAnEnableFlag() {
        var environment = loadConfiguration(Map.of(
            "EUREKA_CLIENT_SERVICEURL_DEFAULTZONE", "http://eureka:8761/eureka/"
        ));

        assertTrue(environment.getRequiredProperty("eureka.client.enabled", Boolean.class));
        assertEquals("http://eureka:8761/eureka/", registryUrl(environment));
    }

    @Test
    void preservesTheExplicitOptOutAndExistingRegistryOverride() {
        var environment = loadConfiguration(Map.of(
            "NOTIFICATION_EUREKA_ENABLED", "false",
            "EUREKA_SERVER_URL", "http://custom-eureka:8761/eureka/"
        ));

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
