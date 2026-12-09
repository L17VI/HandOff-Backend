package ru.handoff.service;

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
}
