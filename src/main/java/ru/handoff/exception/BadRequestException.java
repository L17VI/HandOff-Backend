package ru.handoff.exception;

import org.springframework.http.HttpStatus;

/**
 * Exception representing HTTP 400 Bad Request errors.
 */
public class BadRequestException extends ApiException {

    public BadRequestException(String message) {
        super(HttpStatus.BAD_REQUEST, message);
    }
}
