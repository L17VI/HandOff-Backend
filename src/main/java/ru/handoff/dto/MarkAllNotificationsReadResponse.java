package ru.handoff.dto;

import java.time.Instant;

/**
 * Response payload for marking all unread notifications of the current user as read.
 */
public record MarkAllNotificationsReadResponse(
        int updatedCount,
        Instant readAt
) {
}
