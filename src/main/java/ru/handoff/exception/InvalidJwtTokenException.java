package ru.handoff.exception;

/**
 * Thrown when a JWT token is missing, malformed, expired, has an invalid signature,
 * or does not match the expected token type.
 */
public class InvalidJwtTokenException extends UnauthorizedException {

    public InvalidJwtTokenException(String message) {
        super(message);
    }

    public InvalidJwtTokenException(String message, Throwable cause) {
        super(message, cause);
    }
}
