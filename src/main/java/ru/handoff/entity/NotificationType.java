package ru.handoff.entity;

/**
 * Web notification types matching {@code notifications.notification_type} check constraint.
 */
public enum NotificationType {
    NEW_REQUEST,
    REQUEST_APPROVED,
    REQUEST_REJECTED,
    EXTENSION_DECISION,
    RETURN_REMINDER,
    OVERDUE_ALERT
}
