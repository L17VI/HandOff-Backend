package ru.handoff.config;

import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for in-memory rate limiting on authentication endpoints,
 * bound from {@code app.security.auth-rate-limit.*}.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.security.auth-rate-limit")
public class AuthRateLimitProperties {

    private boolean enabled = true;
    private int maxRequests = 20;
    private long windowSeconds = 60;

    @PostConstruct
    public void validate() {
        if (maxRequests <= 0) {
            throw new IllegalStateException("app.security.auth-rate-limit.max-requests must be positive");
        }
        if (windowSeconds <= 0) {
            throw new IllegalStateException("app.security.auth-rate-limit.window-seconds must be positive");
        }
    }
}
