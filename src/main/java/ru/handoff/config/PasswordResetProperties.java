package ru.handoff.config;

import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fail-fast password reset configuration bound from {@code app.auth.password-reset.*}.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.auth.password-reset")
public class PasswordResetProperties {

    private long tokenTtlSeconds = 1800L;
    private String frontendBaseUrl = "http://localhost:5173";

    @PostConstruct
    public void validate() {
        if (tokenTtlSeconds <= 0) {
            throw new IllegalStateException("app.auth.password-reset.token-ttl-seconds must be positive");
        }
        if (frontendBaseUrl == null || frontendBaseUrl.isBlank()) {
            throw new IllegalStateException(
                    "app.auth.password-reset.frontend-base-url must be configured and non-blank");
        }
        if (frontendBaseUrl.indexOf('\r') >= 0 || frontendBaseUrl.indexOf('\n') >= 0) {
            throw new IllegalStateException(
                    "app.auth.password-reset.frontend-base-url must not contain CR/LF characters");
        }
        String trimmed = frontendBaseUrl.trim();
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            throw new IllegalStateException(
                    "app.auth.password-reset.frontend-base-url must start with http:// or https://");
        }
        if (trimmed.endsWith("/")) {
            throw new IllegalStateException(
                    "app.auth.password-reset.frontend-base-url must not have a trailing slash");
        }
        this.frontendBaseUrl = trimmed;
    }
}
