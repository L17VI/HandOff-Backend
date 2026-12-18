package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Request body for {@code PATCH /api/v1/requests/{id}/issues/{issueId}}.
 */
public record ResolveReturnIssueRequest(
        @JsonProperty("isResolved")
        @NotNull(message = "isResolved is required")
        Boolean isResolved,

        @Size(max = 2000, message = "resolutionNotes must not exceed 2000 characters")
        String resolutionNotes
) {
}
