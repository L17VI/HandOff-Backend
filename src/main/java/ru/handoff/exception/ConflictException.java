package ru.handoff.exception;

import org.springframework.http.HttpStatus;

/**
 * Exception representing HTTP 409 Conflict errors.
 */
public class ConflictException extends ApiException {

    public ConflictException(String message) {
        super(HttpStatus.CONFLICT, message);
    }
}
