package ru.handoff.dto;

/**
 * Generic response payload for {@code POST /api/v1/auth/password-reset/request}
 * preventing user enumeration.
 */
public record PasswordResetRequestedResponse(String message) {
}
