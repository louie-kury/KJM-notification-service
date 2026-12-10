package com.louiekury.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

class SwaggerProfileTest {

    @ParameterizedTest
    @ValueSource(strings = {"local", "dev"})
    void enablesStandaloneSwaggerUiInDevelopmentProfiles(String profile) {
        ConfigurableEnvironment environment = loadConfiguration(profile);

        assertTrue(environment.getRequiredProperty("springdoc.swagger-ui.enabled", Boolean.class));
        assertTrue(environment.getRequiredProperty("springdoc.api-docs.enabled", Boolean.class));
    }

    @Test
    void enablesGatewayOpenApiWithoutAnActiveProfile() {
        ConfigurableEnvironment environment = loadConfiguration();

        assertTrue(environment.getRequiredProperty("springdoc.api-docs.enabled", Boolean.class));
        assertEquals("/api/docs", environment.getRequiredProperty("springdoc.api-docs.path"));
        assertFalse(environment.getRequiredProperty("springdoc.swagger-ui.enabled", Boolean.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"prod", "prod,local", "local,prod", "prod,dev", "dev,prod"})
    void productionDisablesSwaggerRegardlessOfProfileOrder(String profiles) {
        assertSwaggerDisabled(loadConfiguration(profiles.split(",")));
    }

    private static ConfigurableEnvironment loadConfiguration(String... profiles) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addLast(
            new MapPropertySource("bundledConfiguration", Map.of("spring.config.location", "classpath:/"))
        );
        environment.setActiveProfiles(profiles);
        ConfigDataEnvironmentPostProcessor.applyTo(environment);
        return environment;
    }

    private static void assertSwaggerDisabled(ConfigurableEnvironment environment) {
        assertFalse(environment.getRequiredProperty("springdoc.swagger-ui.enabled", Boolean.class));
        assertFalse(environment.getRequiredProperty("springdoc.api-docs.enabled", Boolean.class));
    }
}
