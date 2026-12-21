package ru.handoff.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request payload for {@code POST /api/v1/users/me/change-password}.
 */
public record ChangePasswordRequest(
        @NotBlank(message = "Current password must not be blank")
        @Size(max = 128, message = "Current password must not exceed 128 characters")
        String currentPassword,

        @NotBlank(message = "New password must not be blank")
        @Size(min = 8, max = 128, message = "New password must be between 8 and 128 characters")
        String newPassword
) {

    @Override
    public String toString() {
        return "ChangePasswordRequest[currentPassword=***, newPassword=***]";
    }
}
