package ru.handoff.security;

import ru.handoff.entity.RoleCode;
import ru.handoff.entity.UserRoleEntity;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

/**
 * Immutable active role assignment stored inside {@link AuthenticatedUserPrincipal}.
 * Preserves {@code eventId} so downstream authorization checks can scope {@link RoleCode#EVENT_CURATOR}.
 */
public record ActiveRoleGrant(
        RoleCode code,
        Long eventId,
        Instant validFrom,
        Instant validUntil
) implements Serializable {

    public ActiveRoleGrant {
        Objects.requireNonNull(code, "code must not be null");
    }

    public static ActiveRoleGrant from(UserRoleEntity entity) {
        Objects.requireNonNull(entity, "userRole entity must not be null");
        return new ActiveRoleGrant(
                entity.getRole().getCode(),
                entity.getEventId(),
                entity.getValidFrom(),
                entity.getValidUntil()
        );
    }
}
