package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.UserRoleEntity;

import java.time.Instant;
import java.util.Objects;

/**
 * Active role grant entry inside {@link UserProfileDto}.
 */
public record UserRoleDto(
        RoleCode code,
        Long eventId,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant validFrom,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant validUntil
) {

    public static UserRoleDto from(UserRoleEntity entity) {
        Objects.requireNonNull(entity, "userRole entity must not be null");
        return new UserRoleDto(
                entity.getRole().getCode(),
                entity.getEventId(),
                entity.getValidFrom(),
                entity.getValidUntil()
        );
    }
}
