package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import ru.handoff.entity.RoleCode;

/**
 * Request payload for {@code POST /api/v1/users}.
 */
public record CreateUserRequest(
        @NotBlank(message = "Email must not be blank")
        @Email(message = "Email must be valid")
        @Size(max = 255, message = "Email must not exceed 255 characters")
        String email,

        @NotBlank(message = "Password must not be blank")
        @Size(min = 8, max = 72, message = "Password must be between 8 and 72 characters")
        String password,

        @NotBlank(message = "Full name must not be blank")
        @Size(max = 255, message = "Full name must not exceed 255 characters")
        String fullName,

        @Size(max = 150, message = "Phone or Telegram must not exceed 150 characters")
        String phoneOrTelegram,

        @JsonProperty("isTrusted")
        Boolean isTrusted,

        @NotNull(message = "Role code must not be null")
        RoleCode roleCode,

        Long eventId,

        @Schema(type = "string", format = "date-time", example = "2026-12-31T23:59:59Z")
        String validUntil
) {

    @Override
    public String toString() {
        return "CreateUserRequest[email=" + email
                + ", password=***"
                + ", fullName=" + fullName
                + ", phoneOrTelegram=" + phoneOrTelegram
                + ", isTrusted=" + isTrusted
                + ", roleCode=" + roleCode
                + ", eventId=" + eventId
                + ", validUntil=" + validUntil + "]";
    }
}
