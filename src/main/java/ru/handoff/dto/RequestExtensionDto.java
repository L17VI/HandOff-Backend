package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import ru.handoff.entity.RequestExtensionEntity;
import ru.handoff.entity.RequestExtensionStatus;

import java.time.Instant;
import java.util.Objects;

/**
 * Request extension history item embedded in {@link RequestDetailDto}.
 */
public record RequestExtensionDto(
        Long id,
        Long requestedByUserId,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant oldEndDate,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant newEndDate,
        String reason,
        RequestExtensionStatus status,
        Long reviewedByUserId,
        String rejectionReason,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant createdAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant reviewedAt
) {

    public static RequestExtensionDto from(RequestExtensionEntity entity) {
        Objects.requireNonNull(entity, "requestExtension must not be null");
        return new RequestExtensionDto(
                entity.getId(),
                Objects.requireNonNull(entity.getRequestedByUser(), "requestedByUser must not be null").getId(),
                entity.getOldEndDate(),
                entity.getNewEndDate(),
                entity.getReason(),
                entity.getStatus(),
                entity.getReviewedByUserId(),
                entity.getRejectionReason(),
                entity.getCreatedAt(),
                entity.getReviewedAt()
        );
    }
}
