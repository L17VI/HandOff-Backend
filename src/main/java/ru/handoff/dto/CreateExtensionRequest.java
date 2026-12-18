package ru.handoff.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request body for {@code POST /api/v1/requests/{id}/extensions}.
 */
public record CreateExtensionRequest(
        @NotBlank(message = "newEndDate must not be blank")
        String newEndDate,

        @NotBlank(message = "reason must not be blank")
        @Size(max = 2000, message = "reason must not exceed 2000 characters")
        String reason
) {
}
