package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;

import java.util.List;
import java.util.Objects;

/**
 * Authenticated user profile payload matching {@code UserProfileDto} in API specification.
 */
public record UserProfileDto(
        Long id,
        String email,
        String fullName,
        String phoneOrTelegram,
        @JsonProperty("isTrusted")
        boolean isTrusted,
        @JsonProperty("isActive")
        boolean isActive,
        List<UserRoleDto> roles
) {

    public UserProfileDto {
        roles = roles == null ? List.of() : List.copyOf(roles);
    }

    public static UserProfileDto from(UserEntity user, List<UserRoleEntity> activeRoles) {
        Objects.requireNonNull(user, "user must not be null");
        List<UserRoleDto> roleDtos = activeRoles == null
                ? List.of()
                : activeRoles.stream().map(UserRoleDto::from).toList();
        return new UserProfileDto(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.getPhoneOrTelegram(),
                user.isTrusted(),
                user.isActive(),
                roleDtos
        );
    }
}
