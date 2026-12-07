package ru.handoff.security;

/**
 * Explicit JWT token discriminator claim ({@code tokenType}).
 */
public enum JwtTokenType {
    ACCESS,
    REFRESH
}
