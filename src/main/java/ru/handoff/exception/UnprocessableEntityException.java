package ru.handoff.exception;

import org.springframework.http.HttpStatus;

/**
 * Exception representing HTTP 422 Unprocessable Entity business rule violations.
 */
public class UnprocessableEntityException extends ApiException {

    private static final HttpStatus UNPROCESSABLE_STATUS = HttpStatus.valueOf(422);

    public UnprocessableEntityException(String message) {
        super(UNPROCESSABLE_STATUS, message);
    }
}
