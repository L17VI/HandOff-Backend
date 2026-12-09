package ru.handoff.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import ru.handoff.entity.RoleCode;

/**
 * Request payload for {@code POST /api/v1/users/{id}/roles}.
 */
public record AssignUserRoleRequest(
        @NotNull(message = "Role code must not be null")
        RoleCode roleCode,

        Long eventId,

        @Schema(type = "string", format = "date-time", example = "2026-12-01T00:00:00Z")
        String validFrom,

        @Schema(type = "string", format = "date-time", example = "2026-12-31T23:59:59Z")
        String validUntil
) {
}
