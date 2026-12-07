package ru.handoff.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * Base runtime exception mapped cleanly to an HTTP status by {@link GlobalExceptionHandler}.
 */
@Getter
public class ApiException extends RuntimeException {

    private final HttpStatus status;

    public ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public ApiException(HttpStatus status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
    }
}
