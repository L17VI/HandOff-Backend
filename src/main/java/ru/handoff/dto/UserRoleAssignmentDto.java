package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.UserRoleEntity;

import java.time.Instant;
import java.util.Objects;

/**
 * Role assignment payload with persistence id and audit metadata for user administration.
 */
public record UserRoleAssignmentDto(
        Long id,
        RoleCode code,
        Long eventId,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant validFrom,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant validUntil,
        Long assignedById
) {

    public static UserRoleAssignmentDto from(UserRoleEntity entity) {
        Objects.requireNonNull(entity, "userRole entity must not be null");
        return new UserRoleAssignmentDto(
                entity.getId(),
                entity.getRole().getCode(),
                entity.getEventId(),
                entity.getValidFrom(),
                entity.getValidUntil(),
                entity.getAssignedById()
        );
    }
}
