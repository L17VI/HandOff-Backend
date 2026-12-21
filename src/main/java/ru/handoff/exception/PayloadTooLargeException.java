package ru.handoff.exception;

import org.springframework.http.HttpStatus;

/**
 * Exception representing HTTP 413 Payload Too Large errors.
 */
public class PayloadTooLargeException extends ApiException {

    private static final HttpStatus PAYLOAD_TOO_LARGE_STATUS = HttpStatus.valueOf(413);

    public PayloadTooLargeException(String message) {
        super(PAYLOAD_TOO_LARGE_STATUS, message);
    }
}
