package ru.handoff.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.List;

/**
 * Manual physical unit assignment for a single request item inside {@link ApproveRequestRequest}.
 */
public record UnitAssignmentRequest(
        @NotNull(message = "Request item id must not be null")
        @Positive(message = "Request item id must be positive")
        Long requestItemId,

        @NotEmpty(message = "Unit ids must not be empty")
        List<@NotNull(message = "Unit id must not be null") @Positive(message = "Unit id must be positive") Long> unitIds
) {
}
