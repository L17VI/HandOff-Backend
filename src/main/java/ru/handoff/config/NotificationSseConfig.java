package ru.handoff.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Enables binding of {@link NotificationSseProperties}.
 */
@Configuration
@EnableConfigurationProperties(NotificationSseProperties.class)
public class NotificationSseConfig {
}
