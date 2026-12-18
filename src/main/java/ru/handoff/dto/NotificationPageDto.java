package ru.handoff.dto;

import java.util.List;

/**
 * Paginated response wrapper for user web notifications with total unread badge count.
 */
public record NotificationPageDto(
        List<NotificationDto> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        long unreadCount
) {
}
