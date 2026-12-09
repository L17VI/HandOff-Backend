package ru.handoff.service;

import ru.handoff.exception.BadRequestException;

/**
 * Package-private string normalization helpers shared across services.
 */
final class TextNormalizer {

    private TextNormalizer() {
    }

    static String normalizeOptional(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    static String requireNonBlankBounded(String raw, int maxLength, String fieldName) {
        String normalized = normalizeOptional(raw);
        if (normalized == null) {
            throw new BadRequestException(fieldName + " must not be blank");
        }
        if (normalized.length() > maxLength) {
            throw new BadRequestException(fieldName + " must not exceed " + maxLength + " characters");
        }
        return normalized;
    }

    static String normalizeOptionalBounded(String raw, int maxLength, String fieldName) {
        String normalized = normalizeOptional(raw);
        if (normalized != null && normalized.length() > maxLength) {
            throw new BadRequestException(fieldName + " must not exceed " + maxLength + " characters");
        }
        return normalized;
    }
}
