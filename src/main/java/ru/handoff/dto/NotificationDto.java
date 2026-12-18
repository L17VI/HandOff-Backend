package ru.handoff.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import ru.handoff.entity.NotificationType;

import java.time.Instant;

/**
 * Web notification payload returned by {@code /api/v1/notifications/**}.
 */
public record NotificationDto(
        Long id,
        Long requestId,
        NotificationType notificationType,
        String title,
        String message,
        @JsonProperty("isRead") boolean isRead,
        Instant readAt,
        Instant createdAt
) {
}
