package ru.handoff.service;

import ru.handoff.exception.BadRequestException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Validates and defensively normalizes equipment {@code specs} JSONB maps against DoS/malformed payloads.
 */
final class SpecsValidator {

    static final int MAX_KEY_LENGTH = 100;
    static final int MAX_NESTING_DEPTH = 8;
    static final int MAX_JSON_BYTES = 32_768;

    private SpecsValidator() {
    }

    static Map<String, Object> validateAndNormalize(Map<String, Object> rawSpecs, ObjectMapper objectMapper) {
        if (rawSpecs == null) {
            return new LinkedHashMap<>();
        }
        Map<String, Object> normalized = validateAndCopyMap(rawSpecs, 1);

        final byte[] serialized;
        try {
            serialized = objectMapper.writeValueAsBytes(normalized);
        } catch (JacksonException ex) {
            throw new BadRequestException("Specs must be a valid JSON object");
        }
        if (serialized.length > MAX_JSON_BYTES) {
            throw new BadRequestException("Serialized specs JSON must not exceed " + MAX_JSON_BYTES + " bytes");
        }
        return normalized;
    }

    private static Map<String, Object> validateAndCopyMap(Map<?, ?> source, int depth) {
        if (depth > MAX_NESTING_DEPTH) {
            throw new BadRequestException("Specs nesting depth must not exceed " + MAX_NESTING_DEPTH);
        }

        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            Object rawKey = entry.getKey();
            if (!(rawKey instanceof String key)) {
                throw new BadRequestException("Specs keys must be strings");
            }
            if (key.isBlank()) {
                throw new BadRequestException("Specs keys must not be blank");
            }
            if (key.length() > MAX_KEY_LENGTH) {
                throw new BadRequestException("Specs keys must not exceed " + MAX_KEY_LENGTH + " characters");
            }
            if (key.indexOf('\0') >= 0) {
                throw new BadRequestException("Specs keys must not contain null characters");
            }
            copy.put(key, validateAndCopyValue(entry.getValue(), depth + 1));
        }
        return copy;
    }

    private static Object validateAndCopyValue(Object value, int depth) {
        if (value == null) {
            return null;
        }
        if (value instanceof String str) {
            if (str.indexOf('\0') >= 0) {
                throw new BadRequestException("Specs string values must not contain null characters");
            }
            return str;
        }
        if (value instanceof Boolean) {
            return value;
        }
        if (value instanceof Number number) {
            if (number instanceof Double d && !Double.isFinite(d)) {
                throw new BadRequestException("Specs numeric values must be finite");
            }
            if (number instanceof Float f && !Float.isFinite(f)) {
                throw new BadRequestException("Specs numeric values must be finite");
            }
            return number;
        }
        if (value instanceof Map<?, ?> nestedMap) {
            return validateAndCopyMap(nestedMap, depth);
        }
        if (value instanceof List<?> nestedList) {
            if (depth > MAX_NESTING_DEPTH) {
                throw new BadRequestException("Specs nesting depth must not exceed " + MAX_NESTING_DEPTH);
            }
            List<Object> copy = new ArrayList<>(nestedList.size());
            for (Object item : nestedList) {
                copy.add(validateAndCopyValue(item, depth + 1));
            }
            return copy;
        }
        throw new BadRequestException("Specs contains unsupported value type");
    }
}
