package ru.handoff.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * Request body for {@code POST /api/v1/requests/{id}/return}.
 */
public record ReturnRequestRequest(
        @NotNull(message = "hasIssues is required")
        Boolean hasIssues,

        List<@NotNull(message = "Issue entry must not be null") @Valid ReturnIssueInputRequest> issues
) {
}
