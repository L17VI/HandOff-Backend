package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import ru.handoff.entity.UserEntity;

import java.util.Objects;

/**
 * Compact user summary embedded in {@link RequestDetailDto}.
 */
public record RequestUserSummaryDto(
        Long id,
        String fullName,
        @JsonProperty("isTrusted")
        boolean isTrusted
) {

    public static RequestUserSummaryDto from(UserEntity user) {
        Objects.requireNonNull(user, "user must not be null");
        return new RequestUserSummaryDto(
                user.getId(),
                user.getFullName(),
                user.isTrusted()
        );
    }
}
