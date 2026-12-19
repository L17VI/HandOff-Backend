package ru.handoff.exception;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import ru.handoff.security.RequestCorrelationFilter;

import java.time.Instant;
import java.util.Map;

/**
 * Unified REST error payload matching API specification error semantics.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ApiErrorResponse(
        @JsonFormat(shape = JsonFormat.Shape.STRING, timezone = "UTC")
        Instant timestamp,
        int status,
        String error,
        String message,
        String path,
        String requestId,
        Map<String, String> validationErrors
) {

    public static ApiErrorResponse of(HttpStatus status, String message, String path) {
        return new ApiErrorResponse(
                Instant.now(),
                status.value(),
                status.getReasonPhrase(),
                message,
                path,
                currentRequestId(),
                null
        );
    }

    public static ApiErrorResponse of(
            HttpStatus status,
            String message,
            String path,
            Map<String, String> validationErrors
    ) {
        return new ApiErrorResponse(
                Instant.now(),
                status.value(),
                status.getReasonPhrase(),
                message,
                path,
                currentRequestId(),
                validationErrors == null || validationErrors.isEmpty() ? null : Map.copyOf(validationErrors)
        );
    }

    private static String currentRequestId() {
        String requestId = MDC.get(RequestCorrelationFilter.MDC_REQUEST_ID_KEY);
        return (requestId == null || requestId.isBlank()) ? null : requestId;
    }
}
