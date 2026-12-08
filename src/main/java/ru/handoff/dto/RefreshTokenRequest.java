package ru.handoff.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Request payload for {@code POST /api/v1/auth/refresh}.
 */
public record RefreshTokenRequest(
        @NotBlank(message = "Refresh token must not be blank")
        String refreshToken
) {

    @Override
    public String toString() {
        return "RefreshTokenRequest[refreshToken=***]";
    }
}
