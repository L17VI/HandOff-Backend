package ru.handoff.security;

import java.time.Instant;

/**
 * Validated JWT payload extracted by {@link JwtService}.
 */
public record JwtClaims(
        Long userId,
        String email,
        JwtTokenType tokenType,
        String tokenId,
        Instant issuedAt,
        Instant expiresAt
) {
}
