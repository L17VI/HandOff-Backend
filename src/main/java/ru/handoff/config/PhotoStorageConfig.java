package ru.handoff.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import ru.handoff.storage.LocalFilePhotoStorage;
import ru.handoff.storage.PhotoStorage;

/**
 * Enables binding of {@link PhotoStorageProperties} and registers the active {@link PhotoStorage} adapter.
 */
@Configuration
@EnableConfigurationProperties(PhotoStorageProperties.class)
public class PhotoStorageConfig {

    @Bean
    public PhotoStorage photoStorage(PhotoStorageProperties properties) {
        if ("local".equals(properties.getType())) {
            return new LocalFilePhotoStorage(properties);
        }
        throw new IllegalStateException(
                "Unsupported app.storage.photos.type: '" + properties.getType() + "'");
    }
}
