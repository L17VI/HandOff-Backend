package ru.handoff.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PhotoStoragePropertiesTest {

    @Test
    void shouldAcceptDefaultValuesAndTrimValidInputs() {
        PhotoStorageProperties defaults = new PhotoStorageProperties();
        assertThatNoException().isThrownBy(defaults::validate);
        assertThat(defaults.getType()).isEqualTo("local");
        assertThat(defaults.getLocalDir()).isEqualTo("./data/photos");
        assertThat(defaults.getMaxFileSizeBytes()).isEqualTo(5_242_880L);

        PhotoStorageProperties custom = new PhotoStorageProperties();
        custom.setType("  LOCAL  ");
        custom.setLocalDir("  ./custom-photos  ");
        custom.setMaxFileSizeBytes(PhotoStorageProperties.MAX_ALLOWED_FILE_SIZE_BYTES);
        custom.validate();

        assertThat(custom.getType()).isEqualTo("local");
        assertThat(custom.getLocalDir()).isEqualTo("./custom-photos");
        assertThat(custom.getMaxFileSizeBytes()).isEqualTo(20_971_520L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "s3", "gcs", "ftp"})
    void shouldRejectBlankOrUnsupportedStorageType(String invalidType) {
        PhotoStorageProperties properties = new PhotoStorageProperties();
        properties.setType(invalidType);

        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.storage.photos.type");
    }

    @Test
    void shouldRejectNullStorageType() {
        PhotoStorageProperties properties = new PhotoStorageProperties();
        properties.setType(null);

        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.storage.photos.type");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "photos\r\nmalicious", "photos\nnext", "photos\rnext"})
    void shouldRejectInvalidLocalDir(String invalidDir) {
        PhotoStorageProperties properties = new PhotoStorageProperties();
        properties.setLocalDir(invalidDir);

        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.storage.photos.local-dir");
    }

    @Test
    void shouldRejectNullLocalDir() {
        PhotoStorageProperties properties = new PhotoStorageProperties();
        properties.setLocalDir(null);

        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.storage.photos.local-dir");
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L, -1024L, 20_971_521L, 100_000_000L})
    void shouldRejectOutOfRangeMaxFileSize(long invalidSize) {
        PhotoStorageProperties properties = new PhotoStorageProperties();
        properties.setMaxFileSizeBytes(invalidSize);

        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.storage.photos.max-file-size-bytes");
    }
}
