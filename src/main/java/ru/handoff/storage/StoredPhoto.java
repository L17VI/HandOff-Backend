package ru.handoff.storage;

/**
 * Binary photo payload loaded from a {@link PhotoStorage} backend.
 */
public record StoredPhoto(
        String filename,
        byte[] content,
        String contentType,
        long sizeBytes
) {
}
