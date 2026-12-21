package ru.handoff.dto;

import java.time.Instant;

/**
 * Short-lived single-use ticket allowing an authenticated client to open an SSE notification stream.
 * The raw ticket value is masked in {@link #toString()} so it is never leaked into logs.
 */
public record NotificationStreamTicketDto(
        String ticket,
        Instant expiresAt
) {

    @Override
    public String toString() {
        return "NotificationStreamTicketDto[ticket=***, expiresAt=" + expiresAt + "]";
    }
}
