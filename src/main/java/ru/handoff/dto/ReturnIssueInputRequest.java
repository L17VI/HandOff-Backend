package ru.handoff.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import ru.handoff.entity.ReturnIssueType;

import java.util.List;

/**
 * Input item describing a single equipment return issue for {@code /return} or {@code /verify-return}.
 */
public record ReturnIssueInputRequest(
        @NotNull(message = "unitId is required")
        @Positive(message = "unitId must be a positive number")
        Long unitId,

        @NotNull(message = "issueType is required")
        ReturnIssueType issueType,

        @NotBlank(message = "description must not be blank")
        @Size(max = 2000, message = "description must not exceed 2000 characters")
        String description,

        List<String> photoUrls
) {
}
