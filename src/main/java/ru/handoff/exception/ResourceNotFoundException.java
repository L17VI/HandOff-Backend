package ru.handoff.exception;

import org.springframework.http.HttpStatus;

/**
 * Exception representing HTTP 404 Not Found errors.
 */
public class ResourceNotFoundException extends ApiException {

    public ResourceNotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, message);
    }
}
