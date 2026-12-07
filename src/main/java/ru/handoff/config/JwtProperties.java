package ru.handoff.config;

import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.io.DecodingException;
import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

/**
 * Fail-fast JWT configuration bound from {@code app.jwt.*}.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.jwt")
public class JwtProperties {

    private static final int MIN_SECRET_BYTES = 32;
    private static final Set<String> WEAK_PLACEHOLDERS = Set.of(
            "changeme",
            "change_me",
            "secret",
            "dev-only-change-me"
    );

    private String secret;
    private long accessExpirationSeconds = 900L;
    private long refreshExpirationSeconds = 604800L;

    /**
     * Validates JWT properties on application startup without logging sensitive values.
     */
    @PostConstruct
    public void validate() {
        resolveSigningKeyBytes();
        if (accessExpirationSeconds <= 0) {
            throw new IllegalStateException("app.jwt.access-expiration-seconds must be positive");
        }
        if (refreshExpirationSeconds <= 0) {
            throw new IllegalStateException("app.jwt.refresh-expiration-seconds must be positive");
        }
    }

    /**
     * Validates and decodes the configured secret as Base64 first, falling back to UTF-8 bytes.
     *
     * @return key material of at least 32 bytes (256 bits)
     */
    public byte[] resolveSigningKeyBytes() {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(
                    "JWT secret (app.jwt.secret / JWT_SECRET) must be configured and non-blank");
        }
        String normalized = secret.trim().toLowerCase(Locale.ROOT);
        if (WEAK_PLACEHOLDERS.contains(normalized)) {
            throw new IllegalStateException(
                    "JWT secret (app.jwt.secret / JWT_SECRET) must not use a weak placeholder value");
        }
        byte[] keyBytes = decodeKeyBytes(secret);
        if (keyBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "JWT secret (app.jwt.secret / JWT_SECRET) must be at least 32 bytes (256 bits)");
        }
        return keyBytes;
    }

    private static byte[] decodeKeyBytes(String rawSecret) {
        try {
            return Decoders.BASE64.decode(rawSecret);
        } catch (DecodingException | IllegalArgumentException ex) {
            return rawSecret.getBytes(StandardCharsets.UTF_8);
        }
    }
}
