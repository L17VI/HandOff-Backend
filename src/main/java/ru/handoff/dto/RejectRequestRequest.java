package ru.handoff.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request body for {@code POST /api/v1/requests/{id}/reject}.
 */
public record RejectRequestRequest(
        @NotBlank(message = "Rejection reason must not be blank")
        @Size(max = 2000, message = "Rejection reason must not exceed 2000 characters")
        String rejectionReason
) {
}
