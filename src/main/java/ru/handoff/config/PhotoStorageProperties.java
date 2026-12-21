package ru.handoff.config;

import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Locale;

/**
 * Fail-fast photo storage configuration bound from {@code app.storage.photos.*}.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.storage.photos")
public class PhotoStorageProperties {

    public static final long MAX_ALLOWED_FILE_SIZE_BYTES = 20_971_520L;

    private String type = "local";
    private String localDir = "./data/photos";
    private long maxFileSizeBytes = 5_242_880L;

    @PostConstruct
    public void validate() {
        if (type == null || type.isBlank()) {
            throw new IllegalStateException("app.storage.photos.type must be configured and non-blank");
        }
        String normalizedType = type.trim().toLowerCase(Locale.ROOT);
        if (!"local".equals(normalizedType)) {
            throw new IllegalStateException(
                    "Unsupported app.storage.photos.type: '" + type + "'. Only 'local' is supported");
        }
        this.type = normalizedType;

        if (localDir == null || localDir.isBlank()) {
            throw new IllegalStateException("app.storage.photos.local-dir must be configured and non-blank");
        }
        if (localDir.indexOf('\r') >= 0 || localDir.indexOf('\n') >= 0) {
            throw new IllegalStateException(
                    "app.storage.photos.local-dir must not contain CR/LF characters");
        }
        this.localDir = localDir.trim();

        if (maxFileSizeBytes <= 0 || maxFileSizeBytes > MAX_ALLOWED_FILE_SIZE_BYTES) {
            throw new IllegalStateException(
                    "app.storage.photos.max-file-size-bytes must be between 1 and "
                            + MAX_ALLOWED_FILE_SIZE_BYTES);
        }
    }
}
