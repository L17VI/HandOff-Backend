package ru.handoff.dto;

/**
 * Response payload describing a successfully uploaded photo.
 */
public record UploadedPhotoDto(
        String filename,
        String url,
        String contentType,
        long sizeBytes
) {
}
