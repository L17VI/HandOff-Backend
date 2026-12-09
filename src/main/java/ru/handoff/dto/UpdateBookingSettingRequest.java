package ru.handoff.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request payload for {@code PATCH /api/v1/settings/{settingKey}}.
 */
public record UpdateBookingSettingRequest(
        @NotBlank(message = "Setting value must not be blank")
        @Size(max = 255, message = "Setting value must not exceed 255 characters")
        String settingValue
) {
}
