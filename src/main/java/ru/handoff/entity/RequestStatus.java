package ru.handoff.entity;

/**
 * Request lifecycle statuses matching {@code requests.status} check constraint in V4 migration.
 */
public enum RequestStatus {
    PENDING,
    APPROVED,
    ISSUED,
    OVERDUE,
    RETURNED,
    DISPUTE,
    REJECTED,
    CANCELLED,
    EXPIRED
}
