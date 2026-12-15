package ru.handoff.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * Optional request body for {@code POST /api/v1/requests/{id}/approve}.
 */
public record ApproveRequestRequest(
        List<@NotNull(message = "Unit assignment must not be null") @Valid UnitAssignmentRequest> unitAssignments
) {
}
