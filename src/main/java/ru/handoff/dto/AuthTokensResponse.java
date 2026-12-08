package ru.handoff.dto;

/**
 * JWT token pair response returned on successful login and token refresh.
 */
public record AuthTokensResponse(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresIn
) {

    public static AuthTokensResponse of(String accessToken, String refreshToken, long expiresIn) {
        return new AuthTokensResponse(accessToken, refreshToken, "Bearer", expiresIn);
    }

    @Override
    public String toString() {
        return "AuthTokensResponse[accessToken=***, refreshToken=***, tokenType="
                + tokenType + ", expiresIn=" + expiresIn + "]";
    }
}
