package ru.handoff.storage;

import java.util.regex.Pattern;

/**
 * Validates server-generated photo filenames to block path traversal and unexpected extensions.
 */
public final class PhotoFilenameValidator {

    private static final Pattern VALID_FILENAME_PATTERN = Pattern.compile(
            "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.(jpg|png|webp)$"
    );

    private PhotoFilenameValidator() {
    }

    public static boolean isValid(String filename) {
        return filename != null && VALID_FILENAME_PATTERN.matcher(filename).matches();
    }

    public static String extractExtension(String validFilename) {
        if (!isValid(validFilename)) {
            throw new IllegalArgumentException("Invalid photo filename");
        }
        int dotIndex = validFilename.lastIndexOf('.');
        return validFilename.substring(dotIndex + 1);
    }
}
