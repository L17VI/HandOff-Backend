package ru.handoff.config;

import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * CORS configuration bound from {@code app.cors.*}.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.cors")
public class CorsProperties {

    private List<String> allowedOrigins = new ArrayList<>();

    /**
     * Rejects wildcard origins when credentialed CORS is enabled.
     */
    @PostConstruct
    public void validate() {
        for (String origin : getNormalizedAllowedOrigins()) {
            if ("*".equals(origin)) {
                throw new IllegalStateException(
                        "Wildcard '*' is not allowed in app.cors.allowed-origins when allowCredentials is enabled");
            }
        }
    }

    /**
     * Returns trimmed, non-blank allowed origins.
     *
     * @return immutable list of configured origins
     */
    public List<String> getNormalizedAllowedOrigins() {
        if (allowedOrigins == null || allowedOrigins.isEmpty()) {
            return List.of();
        }
        return allowedOrigins.stream()
                .filter(origin -> origin != null && !origin.isBlank())
                .map(String::trim)
                .toList();
    }
}
