package ru.handoff.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import ru.handoff.config.PhotoStorageProperties;
import ru.handoff.dto.UploadedPhotoDto;
import ru.handoff.exception.BadRequestException;
import ru.handoff.exception.PayloadTooLargeException;
import ru.handoff.exception.ResourceNotFoundException;
import ru.handoff.storage.AllowedImageType;
import ru.handoff.storage.PhotoFilenameValidator;
import ru.handoff.storage.PhotoStorage;
import ru.handoff.storage.StoredPhoto;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

/**
 * Validates, stores, and retrieves uploaded photos using magic-byte inspection and strict size/name limits.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PhotoService {

    public static final String PHOTO_URL_PREFIX = "/api/v1/files/photos/";

    private final PhotoStorage photoStorage;
    private final PhotoStorageProperties properties;

    public UploadedPhotoDto uploadPhoto(MultipartFile file, Long uploadedByUserId) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Photo file must not be empty");
        }

        long maxBytes = properties.getMaxFileSizeBytes();
        if (file.getSize() > maxBytes) {
            throw new PayloadTooLargeException(
                    "Photo file exceeds maximum allowed size of " + maxBytes + " bytes");
        }

        byte[] bytes = readBoundedBytes(file, maxBytes);
        if (bytes.length == 0) {
            throw new BadRequestException("Photo file must not be empty");
        }

        AllowedImageType type = AllowedImageType.detect(bytes)
                .orElseThrow(() -> new BadRequestException(
                        "Unsupported or invalid image file format. Only JPEG, PNG, and WebP are allowed"));

        String filename = UUID.randomUUID() + "." + type.extension();
        photoStorage.store(filename, bytes, type.contentType());

        log.info("Photo uploaded: userId={}, filename={}, contentType={}, sizeBytes={}",
                uploadedByUserId, filename, type.contentType(), bytes.length);

        return new UploadedPhotoDto(
                filename,
                PHOTO_URL_PREFIX + filename,
                type.contentType(),
                bytes.length
        );
    }

    public StoredPhoto getPhoto(String filename) {
        if (!PhotoFilenameValidator.isValid(filename)) {
            throw new BadRequestException("Invalid photo filename");
        }
        return photoStorage.load(filename)
                .orElseThrow(() -> new ResourceNotFoundException("Photo not found"));
    }

    private byte[] readBoundedBytes(MultipartFile file, long maxBytes) {
        int bufferSize = (int) Math.min(8192L, Math.max(1024L, maxBytes));
        byte[] buffer = new byte[bufferSize];
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        long totalRead = 0L;

        try (InputStream input = file.getInputStream()) {
            int read;
            while ((read = input.read(buffer)) != -1) {
                totalRead += read;
                if (totalRead > maxBytes) {
                    throw new PayloadTooLargeException(
                            "Photo file exceeds maximum allowed size of " + maxBytes + " bytes");
                }
                output.write(buffer, 0, read);
            }
        } catch (IOException ex) {
            throw new BadRequestException("Failed to read uploaded photo file");
        }

        return output.toByteArray();
    }
}
