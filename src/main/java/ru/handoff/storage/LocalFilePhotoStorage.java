package ru.handoff.storage;

import lombok.extern.slf4j.Slf4j;
import ru.handoff.config.PhotoStorageProperties;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.Optional;

/**
 * Local filesystem implementation of {@link PhotoStorage} with strict filename and path-traversal guards.
 */
@Slf4j
public class LocalFilePhotoStorage implements PhotoStorage {

    private final Path baseDir;

    public LocalFilePhotoStorage(PhotoStorageProperties properties) {
        Objects.requireNonNull(properties, "properties must not be null");
        this.baseDir = Path.of(properties.getLocalDir()).toAbsolutePath().normalize();
    }

    @Override
    public void store(String filename, byte[] content, String contentType) {
        Objects.requireNonNull(content, "content must not be null");
        Path target = resolveSafePath(filename);

        Path tempFile = null;
        try {
            Files.createDirectories(baseDir);
            tempFile = Files.createTempFile(baseDir, "upload-", ".tmp");
            Files.write(tempFile, content);
            Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING);
            tempFile = null;
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to store photo", ex);
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ex) {
                    log.warn("Failed to clean up temporary upload file {}", tempFile, ex);
                }
            }
        }
    }

    @Override
    public Optional<StoredPhoto> load(String filename) {
        Path target = resolveSafePath(filename);
        if (!Files.exists(target) || !Files.isRegularFile(target)) {
            return Optional.empty();
        }
        try {
            byte[] bytes = Files.readAllBytes(target);
            String extension = PhotoFilenameValidator.extractExtension(filename);
            String contentType = AllowedImageType.fromExtension(extension)
                    .orElseThrow(() -> new IllegalArgumentException("Unsupported photo extension"))
                    .contentType();
            return Optional.of(new StoredPhoto(filename, bytes, contentType, bytes.length));
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to load photo", ex);
        }
    }

    @Override
    public void delete(String filename) {
        Path target = resolveSafePath(filename);
        try {
            Files.deleteIfExists(target);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to delete photo", ex);
        }
    }

    private Path resolveSafePath(String filename) {
        if (!PhotoFilenameValidator.isValid(filename)) {
            throw new IllegalArgumentException("Invalid photo filename");
        }
        Path target = baseDir.resolve(filename).normalize();
        if (!target.startsWith(baseDir) || !baseDir.equals(target.getParent())) {
            throw new IllegalArgumentException("Invalid photo storage path");
        }
        return target;
    }
}
