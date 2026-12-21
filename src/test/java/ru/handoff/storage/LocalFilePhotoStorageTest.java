package ru.handoff.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import ru.handoff.config.PhotoStorageProperties;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalFilePhotoStorageTest {

    @TempDir
    Path tempDir;

    @ParameterizedTest
    @CsvSource({
            "jpg, image/jpeg",
            "png, image/png",
            "webp, image/webp"
    })
    void shouldStoreLoadAndDeleteValidPhotosWithoutTempLeftovers(String ext, String contentType) throws IOException {
        Path storageDir = tempDir.resolve("nested/photos");
        PhotoStorageProperties properties = new PhotoStorageProperties();
        properties.setLocalDir(storageDir.toString());
        LocalFilePhotoStorage storage = new LocalFilePhotoStorage(properties);

        assertThat(Files.exists(storageDir)).isFalse();

        String filename = UUID.randomUUID() + "." + ext;
        byte[] content = new byte[]{1, 2, 3, 4, 5};

        storage.store(filename, content, contentType);

        assertThat(Files.isDirectory(storageDir)).isTrue();
        try (var stream = Files.list(storageDir)) {
            List<String> files = stream.map(p -> p.getFileName().toString()).toList();
            assertThat(files).containsExactly(filename);
        }

        Optional<StoredPhoto> loaded = storage.load(filename);
        assertThat(loaded).isPresent();
        assertThat(loaded.get().filename()).isEqualTo(filename);
        assertThat(loaded.get().content()).isEqualTo(content);
        assertThat(loaded.get().contentType()).isEqualTo(contentType);
        assertThat(loaded.get().sizeBytes()).isEqualTo(content.length);

        storage.delete(filename);
        assertThat(storage.load(filename)).isEmpty();
    }

    @Test
    void shouldReturnEmptyWhenPhotoDoesNotExistOrIsDirectory() throws IOException {
        PhotoStorageProperties properties = new PhotoStorageProperties();
        properties.setLocalDir(tempDir.toString());
        LocalFilePhotoStorage storage = new LocalFilePhotoStorage(properties);

        String missing = UUID.randomUUID() + ".jpg";
        assertThat(storage.load(missing)).isEmpty();

        String dirName = UUID.randomUUID() + ".png";
        Files.createDirectory(tempDir.resolve(dirName));
        assertThat(storage.load(dirName)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "../secret.jpg",
            "..%2fsecret.jpg",
            "sub/550e8400-e29b-41d4-a716-446655440000.jpg",
            "not-a-uuid.jpg",
            "550e8400-e29b-41d4-a716-446655440000.svg",
            "550e8400-e29b-41d4-a716-446655440000.jpeg",
            "550E8400-E29B-41D4-A716-446655440000.jpg",
            ""
    })
    void shouldRejectInvalidAndTraversalFilenames(String badFilename) {
        PhotoStorageProperties properties = new PhotoStorageProperties();
        properties.setLocalDir(tempDir.toString());
        LocalFilePhotoStorage storage = new LocalFilePhotoStorage(properties);

        assertThatThrownBy(() -> storage.store(badFilename, new byte[]{1}, "image/jpeg"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.load(badFilename))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.delete(badFilename))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
