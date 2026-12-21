package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import ru.handoff.entity.RequestStatus;
import ru.handoff.entity.RequestStatusHistoryEntity;
import ru.handoff.entity.UserEntity;

import java.time.Instant;
import java.util.Objects;

/**
 * Chronological status transition entry for a booking request.
 */
public record RequestStatusHistoryDto(
        Long id,
        RequestStatus fromStatus,
        RequestStatus toStatus,
        Long changedByUserId,
        String changedByFullName,
        String comment,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant changedAt
) {

    public static RequestStatusHistoryDto from(RequestStatusHistoryEntity entity) {
        Objects.requireNonNull(entity, "entity must not be null");
        UserEntity actor = entity.getChangedByUser();
        return new RequestStatusHistoryDto(
                entity.getId(),
                entity.getFromStatus(),
                entity.getToStatus(),
                actor != null ? actor.getId() : null,
                actor != null ? actor.getFullName() : null,
                entity.getComment(),
                entity.getChangedAt()
        );
    }
}
