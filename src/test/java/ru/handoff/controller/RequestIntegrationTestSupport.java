package ru.handoff.controller;

import org.springframework.test.context.DynamicPropertyRegistry;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * Shared ephemeral JWT secret and bounded Hikari pool configuration for request integration tests
 * so Spring TestContext reuses a single ApplicationContext without exhausting PostgreSQL connections.
 */
public final class RequestIntegrationTestSupport {

    private static final String EPHEMERAL_JWT_SECRET = generateEphemeralJwtSecret();

    private RequestIntegrationTestSupport() {
    }

    public static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("app.jwt.secret", () -> EPHEMERAL_JWT_SECRET);
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "5");
        registry.add("app.scheduling.enabled", () -> "false");
        registry.add("app.mail.enabled", () -> "false");
        registry.add("app.security.auth-rate-limit.enabled", () -> "false");
    }

    private static String generateEphemeralJwtSecret() {
        byte[] keyBytes = new byte[32];
        new SecureRandom().nextBytes(keyBytes);
        return Base64.getEncoder().encodeToString(keyBytes);
    }
}
