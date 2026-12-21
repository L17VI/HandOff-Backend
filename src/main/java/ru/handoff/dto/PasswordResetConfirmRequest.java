package ru.handoff.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request payload for {@code POST /api/v1/auth/password-reset/confirm}.
 */
public record PasswordResetConfirmRequest(
        @NotBlank(message = "Token must not be blank")
        @Size(max = 256, message = "Token must not exceed 256 characters")
        String token,

        @NotBlank(message = "New password must not be blank")
        @Size(min = 8, max = 128, message = "New password must be between 8 and 128 characters")
        String newPassword
) {

    @Override
    public String toString() {
        return "PasswordResetConfirmRequest[token=***, newPassword=***]";
    }
}
