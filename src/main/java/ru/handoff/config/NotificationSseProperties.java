package ru.handoff.config;

import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fail-fast SSE notification configuration bound from {@code app.notifications.sse.*}.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.notifications.sse")
public class NotificationSseProperties {

    private long ticketTtlSeconds = 30L;
    private long emitterTimeoutMs = 300_000L;
    private int maxConnectionsPerUser = 5;

    @PostConstruct
    public void validate() {
        if (ticketTtlSeconds <= 0) {
            throw new IllegalStateException("app.notifications.sse.ticket-ttl-seconds must be positive");
        }
        if (emitterTimeoutMs <= 0) {
            throw new IllegalStateException("app.notifications.sse.emitter-timeout-ms must be positive");
        }
        if (maxConnectionsPerUser <= 0) {
            throw new IllegalStateException("app.notifications.sse.max-connections-per-user must be positive");
        }
    }
}
