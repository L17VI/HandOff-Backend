package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * Request body for {@code POST /api/v1/requests/{id}/verify-return}.
 */
public record VerifyReturnRequest(
        @JsonProperty("isComplete")
        @NotNull(message = "isComplete is required")
        Boolean isComplete,

        List<@NotNull(message = "Issue entry must not be null") @Valid ReturnIssueInputRequest> issues
) {
}
