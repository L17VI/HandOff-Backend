package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Administrative user representation returned by user-management endpoints (never contains {@code passwordHash}).
 */
public record UserManagementDto(
        Long id,
        String email,
        String fullName,
        String phoneOrTelegram,
        @JsonProperty("isTrusted")
        boolean isTrusted,
        @JsonProperty("isActive")
        boolean isActive,
        List<UserRoleAssignmentDto> roles,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant createdAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant updatedAt
) {

    public UserManagementDto {
        roles = roles == null ? List.of() : List.copyOf(roles);
    }

    public static UserManagementDto from(UserEntity user, List<UserRoleEntity> roles) {
        Objects.requireNonNull(user, "user must not be null");
        List<UserRoleAssignmentDto> roleDtos = roles == null
                ? List.of()
                : roles.stream().map(UserRoleAssignmentDto::from).toList();
        return new UserManagementDto(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.getPhoneOrTelegram(),
                user.isTrusted(),
                user.isActive(),
                roleDtos,
                user.getCreatedAt(),
                user.getUpdatedAt()
        );
    }
}
