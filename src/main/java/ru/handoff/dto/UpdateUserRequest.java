package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Size;

/**
 * Request payload for {@code PATCH /api/v1/users/{id}}.
 */
public record UpdateUserRequest(
        @Size(max = 255, message = "Full name must not exceed 255 characters")
        String fullName,

        @Size(max = 150, message = "Phone or Telegram must not exceed 150 characters")
        String phoneOrTelegram,

        @JsonProperty("isTrusted")
        Boolean isTrusted,

        @JsonProperty("isActive")
        Boolean isActive
) {
}
