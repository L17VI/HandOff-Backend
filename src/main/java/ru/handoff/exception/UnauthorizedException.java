package ru.handoff.exception;

import org.springframework.http.HttpStatus;

/**
 * Exception representing HTTP 401 Unauthorized errors.
 */
public class UnauthorizedException extends ApiException {

    public UnauthorizedException(String message) {
        super(HttpStatus.UNAUTHORIZED, message);
    }

    public UnauthorizedException(String message, Throwable cause) {
        super(HttpStatus.UNAUTHORIZED, message, cause);
    }
}
