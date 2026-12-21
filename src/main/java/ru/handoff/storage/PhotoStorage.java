package ru.handoff.storage;

import java.util.Optional;

/**
 * Storage adapter abstraction for uploaded photos (local filesystem now, S3-compatible later).
 */
public interface PhotoStorage {

    void store(String filename, byte[] content, String contentType);

    Optional<StoredPhoto> load(String filename);

    void delete(String filename);
}
