package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.UsageLocationType;

import java.time.Instant;
import java.util.List;

/**
 * Full booking request card payload matching {@code RequestDetailDto} in {@code docs/API_SPEC.md}.
 */
public record RequestDetailDto(
        Long id,
        RequestUserSummaryDto user,
        RequestEventSummaryDto event,
        TaskTypeSummaryDto taskType,
        String purpose,
        String usageLocation,
        String usageBuilding,
        UsageLocationType usageLocationType,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant startDate,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant endDate,
        RequestStatus status,
        boolean inQueue,
        boolean requiresOwnerApproval,
        boolean hasPendingExtension,
        @JsonProperty("isReturnVerified")
        boolean isReturnVerified,
        Long reviewedByUserId,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant reviewedAt,
        String rejectionReason,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant actualIssuedAt,
        Long issuedByUserId,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant actualReturnedAt,
        Long receivedByUserId,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant createdAt,
        List<RequestItemDto> items,
        List<RequestExtensionDto> extensions,
        List<ReturnIssueDto> returnIssues,
        List<RequestStatusHistoryDto> statusHistory
) {

    public RequestDetailDto {
        items = items == null ? List.of() : List.copyOf(items);
        extensions = extensions == null ? List.of() : List.copyOf(extensions);
        returnIssues = returnIssues == null ? List.of() : List.copyOf(returnIssues);
        statusHistory = statusHistory == null ? List.of() : List.copyOf(statusHistory);
    }
}
