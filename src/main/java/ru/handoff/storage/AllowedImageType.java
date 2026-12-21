package ru.handoff.storage;

import java.util.Optional;

/**
 * Image formats permitted for upload, detected strictly by magic bytes.
 */
public enum AllowedImageType {

    JPEG("jpg", "image/jpeg"),
    PNG("png", "image/png"),
    WEBP("webp", "image/webp");

    private final String extension;
    private final String contentType;

    AllowedImageType(String extension, String contentType) {
        this.extension = extension;
        this.contentType = contentType;
    }

    public String extension() {
        return extension;
    }

    public String contentType() {
        return contentType;
    }

    public static Optional<AllowedImageType> detect(byte[] bytes) {
        if (bytes == null) {
            return Optional.empty();
        }
        if (isJpeg(bytes)) {
            return Optional.of(JPEG);
        }
        if (isPng(bytes)) {
            return Optional.of(PNG);
        }
        if (isWebp(bytes)) {
            return Optional.of(WEBP);
        }
        return Optional.empty();
    }

    public static Optional<AllowedImageType> fromExtension(String ext) {
        if (ext == null) {
            return Optional.empty();
        }
        return switch (ext) {
            case "jpg" -> Optional.of(JPEG);
            case "png" -> Optional.of(PNG);
            case "webp" -> Optional.of(WEBP);
            default -> Optional.empty();
        };
    }

    private static boolean isJpeg(byte[] bytes) {
        return bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF;
    }

    private static boolean isPng(byte[] bytes) {
        return bytes.length >= 8
                && (bytes[0] & 0xFF) == 0x89
                && (bytes[1] & 0xFF) == 0x50
                && (bytes[2] & 0xFF) == 0x4E
                && (bytes[3] & 0xFF) == 0x47
                && (bytes[4] & 0xFF) == 0x0D
                && (bytes[5] & 0xFF) == 0x0A
                && (bytes[6] & 0xFF) == 0x1A
                && (bytes[7] & 0xFF) == 0x0A;
    }

    private static boolean isWebp(byte[] bytes) {
        return bytes.length >= 12
                && (bytes[0] & 0xFF) == 0x52
                && (bytes[1] & 0xFF) == 0x49
                && (bytes[2] & 0xFF) == 0x46
                && (bytes[3] & 0xFF) == 0x46
                && (bytes[8] & 0xFF) == 0x57
                && (bytes[9] & 0xFF) == 0x45
                && (bytes[10] & 0xFF) == 0x42
                && (bytes[11] & 0xFF) == 0x50;
    }
}
